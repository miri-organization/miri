"""카페·메뉴 원본 CSV(source/)를 등록 SQL과 ID 매핑으로 변환한다.

표준 라이브러리만 쓴다. 같은 입력이면 항상 같은 결과를 만든다.

사용법 (backend/sql/cafe-menu-data에서):
    python tools/generate.py --init               # 최초 생성. 매핑·변경분·체크섬이 하나도 없을 때만 실행된다
    python tools/generate.py                      # 갱신. 원본이 바뀌면 mapping/만 다시 쓴다(새 항목에만 새 ID)
    python tools/generate.py --check              # 검증만 한다. 다르거나 손상되었으면 종료 코드 1
    python tools/generate.py --register changes/0002-price-update.sql  # 직접 작성한 변경분의 체크섬을 기록한다

입력
    source/Cafe.csv, source/Menu.csv, source/MenuPrice.csv  등록 대상(정규화된 시트)
    source/수집양식_8.3.csv                                   대조용. 등록에 쓰지 않는다
    mapping/*.csv                                            이미 정한 DB ID. 갱신·검증에서는 모두 있어야 한다
    changes/checksums.csv                                    변경분 SQL의 SHA-256, 0001을 만든 원본의 SHA-256,
                                                             ID 매핑별 'DB ID ↔ 원본 키' 관계의 SHA-256
출력
    mapping/*.csv                        원본 ID ↔ DB ID 매핑
    changes/0001-initial-load.sql        최초 등록 SQL (--init에서만 쓴다. 이후에는 덮어쓰지 않는다)
    changes/checksums.csv                (--init, --register, 그리고 갱신에서 새 ID가 생겼을 때 ID 기록만 쓴다)

갱신·검증은 다음을 모두 확인한 뒤에만 파일을 쓴다. 하나라도 어긋나면 아무 파일도 바꾸지 않고 종료 코드 1로 끝난다.
    - changes/의 .sql 파일이 모두 파일명 규칙에 맞고 checksums.csv에 있으며 SHA-256이 같다(파일 안의 헤더로 판단하지 않는다)
    - 5개 ID 매핑 파일이 모두 있고 헤더, 정수 ID, ID 범위, 중복, 부모 참조가 맞다
    - 5개 ID 매핑의 'DB ID ↔ 원본 키' 관계가 checksums.csv의 기록과 같다(행 누락, ID 변경 검출)
    - 원본이 0001을 만든 원본과 같으면, 다시 만든 0001이 저장소의 0001과 같다

방법과 근거는 backend/sql/cafe-menu-data/README.md.
"""

import csv
import hashlib
import io
import os
import re
import sys
from collections import OrderedDict, defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SOURCE = os.path.join(ROOT, "source")
MAPPING = os.path.join(ROOT, "mapping")
CHANGES = os.path.join(ROOT, "changes")
INITIAL_LOAD = os.path.join(CHANGES, "0001-initial-load.sql")
INITIAL_LOAD_NAME = "0001-initial-load.sql"
CHECKSUMS = os.path.join(CHANGES, "checksums.csv")
CHECKSUM_COLUMNS = ["file", "sha256", "source_sha256"]
# 변경분 SQL 파일명 규칙. --check와 --register가 같은 규칙을 쓴다. changes/의 .sql 파일 중 규칙에 맞지 않는 것은 오류다.
CHANGE_FILE = re.compile(r"[0-9]{4}-[A-Za-z0-9_.-]+\.sql")
CHANGE_FILE_RULE = "4자리 번호-영문·숫자·_·.·-.sql (예: 0002-price-update.sql)"

# ---------------------------------------------------------------------------
# 승인된 등록 범위 (프로젝트 책임자 결정, 2026-11-29). 바꾸면 README의 결정 기록도 고친다.
# ---------------------------------------------------------------------------

# 원본 카페 ID → DB 카페. ID는 지점별 고정 ID 범위(cafe-menu-schema.md 8.3)의 지점 번호다.
CAFES = OrderedDict([
    ("CAFE001", {"id": 1, "name": "빽다방 성남가천대역점",
                 "address": "경기도 성남시 수정구 성남대로 1330", "display_order": 1}),
    ("CAFE002", {"id": 2, "name": "메가MGC커피 가천대역점",
                 "address": "경기도 성남시 수정구 성남대로 1334 경원프라자 1층 108호", "display_order": 2}),
    ("CAFE003", {"id": 3, "name": "스타벅스 가천대학교점",
                 "address": "경기도 성남시 수정구 성남대로 1342", "display_order": 3}),
])

# 등록하지 않는 메뉴. 원본에는 그대로 둔다.
EXCLUDED_MENUS = {"SB029": "토피 넛 라떼. 판매 여부 확인 전까지 등록하지 않는다"}

# HOT·ICE 메뉴로 나누는 메뉴. 온도에 따라 파는 사이즈가 달라(ICE Short 없음) 온도·사이즈 옵션의
# 단순 합산(정책 5.3, M6)으로는 ICE Short를 막을 수 없다. 도구는 이 목록이 원본에서 계산한
# "옵션 합산으로 표현할 수 없는 메뉴"와 정확히 같은지 확인한다.
SPLIT_MENUS = ["SB006", "SB014", "SB015", "SB016", "SB017", "SB018",
               "SB019", "SB020", "SB021", "SB022", "SB038", "SB056"]

# 나눈 메뉴의 이름 규칙(2026-11-29 사용자 확정). 이름은 여기서만 정한다.
def split_menu_name(name, temperature):
    """나눈 메뉴의 이름. 두 메뉴 모두 온도를 괄호로 붙인다. 예: '카페 아메리카노 (HOT)', '카페 아메리카노 (ICE)'."""
    return f"{name} ({temperature})"


# 추가 옵션(온도·사이즈 밖). 변경분 파일별 승인 범위(2026-12-04 사용자 승인). 바꾸면 README 2·10장도 고친다.
#   - 원본 OptionGroup·Option 시트에 있는 그룹만 등록한다. 승인은 원본을 좁히기만 한다(메뉴 일부, 옵션 일부).
#     그룹의 최소·최대 선택, 옵션의 이름·추가 가격·순서는 원본 값을 쓴다(옵션을 줄이면 최대 선택도 그 수로 줄인다).
#   - 선택 그룹(최소 0)만 받는다. 고르지 않아도 되므로 기존 주문 품목과 기본 선택 조합이 그대로 유효하다.
#   - 나눈 메뉴(SPLIT_MENUS)는 HOT·ICE 메뉴 모두에 붙인다(원본 그룹이 온도를 나누기 전 메뉴에 있다).
#   - 이미 적용한 변경분의 범위는 고치지 않는다. 새 승인은 새 변경분 파일로 추가한다.
# 항목: (그룹 이름, 원본 메뉴 ID 목록, 등록할 옵션 이름(None이면 원본 그룹의 옵션 전부))
EXTRA_OPTION_CHANGES = OrderedDict([
    ("0002-custom-options.sql", [
        # 대표 커피 메뉴의 샷·시럽. 빽다방(2026-11-29)·메가(2026-11-27)는 팀원 매장 확인 금액,
        # 스타벅스는 2024-08-02 가격 조정 공지(엑스트라 800원) 기준이다. 회원 무료 혜택은 반영하지 않는다(할인 미지원).
        ("샷 추가", ["PK002", "PK004", "PK024", "PK027", "PK028",
                    "MG002", "MG007", "MG008", "MG010", "MG011", "MG012",
                    "SB015", "SB016", "SB017", "SB019", "SB020", "SB021"], None),
        ("시럽 추가", ["PK002", "PK004", "PK024", "PK027", "PK028",
                     "MG002", "MG007", "MG008", "MG010", "MG011", "MG012",
                     "SB015", "SB016", "SB017", "SB019", "SB020", "SB021"], None),
        # 우유 변경: 위 메뉴 중 원본 시트에 그룹이 있는 라떼만(빽다방·메가의 카페라떼, 바닐라라떼)
        ("우유 변경", ["PK004", "PK024", "MG007", "MG010"], None),
        # 스타벅스 원두: 가천대학교점 메뉴 목록(2026-11-27)에 메뉴별로 표시된 옵션. 나눈 메뉴, SB012, SB029는 제외
        ("원두", ["SB001", "SB009", "SB010", "SB011", "SB013", "SB024", "SB025",
                 "SB026", "SB027", "SB028", "SB041", "SB047"], None),
        # SB023 커피 스타벅스 더블 샷은 메뉴 목록에 1/2디카페인만 있다
        ("원두", ["SB023"], ["1/2디카페인"]),
    ]),
])
EXTRA_PRICE_STATUS = "금액 확인"


GROUP_TEMPERATURE = "온도"
GROUP_SIZE = "사이즈"
TEMPERATURES = ["HOT", "ICE"]
NO_TEMPERATURE = "-"          # 병음료. 온도 그룹을 만들지 않는다
SINGLE_SIZE = "단일"          # 사이즈가 하나뿐이라 표시하지 않는 메뉴. 사이즈 그룹을 만들지 않는다
SIZES = OrderedDict([("숏", "Short"), ("톨", "Tall"), ("그란데", "Grande"), ("벤티", "Venti"),
                     ("솔로", "Solo"), ("도피오", "Doppio")])
DEFAULT_SIZE = "Tall"         # 있으면 기본값. 없으면 가장 싼 사이즈

# 이 출처로 시작하는 가격만 공식 앱·매장 확인 기록이다. 나머지는 등록하되 재검증 대상으로 표시한다.
VERIFIED_PRICE_SOURCES = ("팀원 앱 확인", "팀원 매장 확인")

# 수집양식_8.3 시트의 지점명(대조용). 스타벅스는 확정 전 이름이다.
FORM_CAFES = {"빽다방 성남가천대역점": "CAFE001", "메가MGC커피 가천대역점": "CAFE002",
              "스타벅스 가천대점": "CAFE003"}

# 컬럼 길이 (V3__create_cafe_menu.sql)
MAX_LENGTH = {"cafe": 60, "address": 200, "category": 40, "menu": 60, "group": 40, "option": 40}

# 샘플 데이터 전용 ID(900000 이상)는 쓰지 않는다.
SAMPLE_ID_START = 900000


def id_range(kind, cafe_id):
    """지점별 고정 ID 범위 (cafe-menu-schema.md 8.3). 지점 1: 카테고리 1001~1099, 메뉴 1101~1999,
    그룹 11001~19999, 옵션 110001~199999. 지점 2는 2001~부터."""
    n = cafe_id
    return {
        "category": (n * 1000 + 1, n * 1000 + 99),
        "menu": (n * 1000 + 101, n * 1000 + 999),
        "group": (n * 10000 + 1001, n * 10000 + 9999),
        "option": (n * 100000 + 10001, n * 100000 + 99999),
    }[kind]


class DataError(Exception):
    pass


def fail(message):
    raise DataError(message)


def read_csv(name):
    with open(os.path.join(SOURCE, name), encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


# ---------------------------------------------------------------------------
# 1. 원본 읽기와 검증
# ---------------------------------------------------------------------------

def load_source():
    cafes = read_csv("Cafe.csv")
    for row in cafes:
        approved = CAFES.get(row["cafe_id"]) or fail(f"승인되지 않은 카페: {row['cafe_id']}")
        if f"{row['brand_name']} {row['branch_name']}" != approved["name"]:
            fail(f"카페 이름이 승인 내용과 다르다: {row}")
    if {row["cafe_id"] for row in cafes} != set(CAFES):
        fail("Cafe 시트와 승인된 카페 목록이 다르다")

    menus = OrderedDict()
    for row in read_csv("Menu.csv"):
        if row["menu_id"] in menus:
            fail(f"메뉴 ID 중복: {row['menu_id']}")
        if row["cafe_id"] not in CAFES:
            fail(f"알 수 없는 카페: {row}")
        menus[row["menu_id"]] = row

    prices = defaultdict(OrderedDict)
    price_rows = read_csv("MenuPrice.csv")
    seen_price_ids = set()
    for row in price_rows:
        menu = menus.get(row["menu_id"]) or fail(f"없는 메뉴의 가격: {row}")
        if row["price_id"] in seen_price_ids:
            fail(f"가격 ID 중복: {row['price_id']}")
        seen_price_ids.add(row["price_id"])
        if row["cafe_id"] != menu["cafe_id"] or row["menu_name"] != menu["menu_name"]:
            fail(f"가격 행의 카페·메뉴명이 메뉴 시트와 다르다: {row}")
        if row["temperature"] not in TEMPERATURES + [NO_TEMPERATURE]:
            fail(f"알 수 없는 온도: {row}")
        if row["size"] not in SIZES and row["size"] != SINGLE_SIZE:
            fail(f"알 수 없는 사이즈: {row}")
        if not row["price_krw"].isdigit():
            fail(f"가격이 0 이상의 정수가 아니다: {row}")
        key = (row["temperature"], row["size"])
        if key in prices[row["menu_id"]]:
            fail(f"같은 메뉴·온도·사이즈의 가격이 두 개다: {row}")
        prices[row["menu_id"]][key] = row

    for menu_id, menu in menus.items():
        rows = prices.get(menu_id) or fail(f"가격이 없는 메뉴: {menu_id}")
        temperatures = {t for t, _ in rows}
        if temperatures != set(menu["available_temperature"].split("|")):
            fail(f"메뉴 시트의 온도와 가격 행의 온도가 다르다: {menu_id}")
        sizes = {s for _, s in rows}
        listed = set(menu["available_sizes"].split("|"))
        if sizes != listed:
            fail(f"메뉴 시트의 사이즈와 가격 행의 사이즈가 다르다: {menu_id} {listed} {sizes}")
    for menu_id in EXCLUDED_MENUS:
        menus.get(menu_id) or fail(f"제외할 메뉴가 원본에 없다: {menu_id}")
    return menus, prices


def is_additive(rows):
    """모든 온도 × 사이즈 조합에 가격이 있고, 가격이 '기본 + 온도 차액 + 사이즈 차액'으로 표현되는가."""
    temperatures = [t for t in TEMPERATURES + [NO_TEMPERATURE] if any(k[0] == t for k in rows)]
    sizes = [s for s in list(SIZES) + [SINGLE_SIZE] if any(k[1] == s for k in rows)]
    if len(rows) != len(temperatures) * len(sizes):
        return False
    price = {k: int(v["price_krw"]) for k, v in rows.items()}
    t0, s0 = temperatures[0], sizes[0]
    return all(price[(t, s)] == price[(t, s0)] + price[(t0, s)] - price[(t0, s0)]
               for t in temperatures for s in sizes)


# ---------------------------------------------------------------------------
# 2. 등록할 메뉴와 옵션 구성
# ---------------------------------------------------------------------------

def build_catalog(menus, prices):
    not_additive = sorted(m for m in menus if m not in EXCLUDED_MENUS and not is_additive(prices[m]))
    if not_additive != sorted(SPLIT_MENUS):
        fail(f"옵션 합산으로 표현할 수 없는 메뉴가 승인된 분리 목록과 다르다: {not_additive}")

    categories = OrderedDict()   # (source_cafe_id, name) → [final menu]
    for menu_id, menu in menus.items():
        if menu_id in EXCLUDED_MENUS:
            continue
        rows = prices[menu_id]
        if menu_id in SPLIT_MENUS:
            variants = []
            for temperature in TEMPERATURES:
                part = OrderedDict((k, v) for k, v in rows.items() if k[0] == temperature)
                part or fail(f"나눌 메뉴에 {temperature} 가격이 없다: {menu_id}")
                variants.append((temperature, split_menu_name(menu["menu_name"], temperature), part))
        else:
            variants = [("", menu["menu_name"], rows)]
        key = (menu["cafe_id"], menu["category"])
        for split_temperature, name, part in variants:
            categories.setdefault(key, []).append(build_menu(menu, split_temperature, name, part))
    attach_extra_groups(categories, menus)
    return categories


def load_extra_source():
    """원본 OptionGroup·Option 시트. (원본 메뉴 ID, 그룹 이름) → 그룹. 온도·사이즈는 MenuPrice에 있어 여기 없다."""
    groups = OrderedDict()
    by_id = {}
    for row in read_csv("OptionGroup.csv"):
        key = (row["menu_id"], row["group_name"])
        if key in groups or row["option_group_id"] in by_id:
            fail(f"원본 옵션 그룹 중복: {row}")
        if not (row["min_select"].isdigit() and row["max_select"].isdigit()):
            fail(f"원본 옵션 그룹의 선택 개수가 정수가 아니다: {row}")
        group = {"min_select": int(row["min_select"]), "max_select": int(row["max_select"]), "options": []}
        groups[key] = group
        by_id[row["option_group_id"]] = group
    for row in read_csv("Option.csv"):
        group = by_id.get(row["option_group_id"]) or fail(f"없는 원본 그룹의 옵션: {row}")
        if not (row["additional_price_krw"].isdigit() and row["display_order"].isdigit()):
            fail(f"원본 옵션의 추가 가격·순서가 0 이상의 정수가 아니다: {row}")
        group["options"].append({"name": row["option_name"], "extra_price": int(row["additional_price_krw"]),
                                 "order": int(row["display_order"]), "status": row["status"]})
    for group in groups.values():
        group["options"].sort(key=lambda o: o["order"])
    return groups


def attach_extra_groups(categories, menus):
    """승인한 추가 옵션 그룹을 메뉴의 extra_groups에 붙인다. 0001의 groups와 섞지 않는다(0001은 다시 만들어도 같아야 한다)."""
    source = load_extra_source()
    built = defaultdict(list)
    for final_menus in categories.values():
        for menu in final_menus:
            menu["extra_groups"] = []
            built[menu["source_menu_id"]].append(menu)
    seen = set()
    for change, entries in EXTRA_OPTION_CHANGES.items():
        CHANGE_FILE.fullmatch(change) and change != INITIAL_LOAD_NAME or fail(f"추가 옵션 변경분 이름이 잘못되었다: {change}")
        for group_name, menu_ids, option_names in entries:
            if group_name in (GROUP_TEMPERATURE, GROUP_SIZE):
                fail(f"온도·사이즈는 추가 옵션으로 등록하지 않는다: {group_name}")
            for menu_id in menu_ids:
                if menu_id not in menus or menu_id in EXCLUDED_MENUS:
                    fail(f"추가 옵션을 붙일 메뉴가 원본에 없거나 제외 메뉴다: {menu_id}")
                if (menu_id, group_name) in seen:
                    fail(f"같은 메뉴에 같은 추가 옵션 그룹을 두 번 승인했다: {menu_id} {group_name}")
                seen.add((menu_id, group_name))
                group = source.get((menu_id, group_name)) or fail(
                    f"원본 시트에 없는 추가 옵션 그룹이다(승인은 원본을 좁히기만 한다): {menu_id} {group_name}")
                names = [o["name"] for o in group["options"]]
                chosen = names if option_names is None else option_names
                unknown = [n for n in chosen if n not in names]
                if unknown or not chosen or len(set(chosen)) != len(chosen):
                    fail(f"원본 그룹에 없는 옵션이거나 비어 있다: {menu_id} {group_name} {unknown or chosen}")
                options = [o for o in group["options"] if o["name"] in chosen]
                unconfirmed = [o["name"] for o in options if o["status"] != EXTRA_PRICE_STATUS]
                if unconfirmed:
                    fail(f"금액이 확인되지 않은 옵션이다: {menu_id} {group_name} {unconfirmed}")
                if group["min_select"] != 0:
                    fail(f"추가 옵션은 선택 그룹(최소 0)만 받는다: {menu_id} {group_name}")
                max_select = min(group["max_select"], len(options))
                if max_select < 1:
                    fail(f"추가 옵션 그룹의 최대 선택이 1보다 작다: {menu_id} {group_name}")
                for menu in built[menu_id]:
                    menu["extra_groups"].append({
                        "name": group_name, "change": change, "min_select": 0, "max_select": max_select,
                        "options": [{"name": o["name"], "source": o["name"], "extra_price": o["extra_price"],
                                     "is_default": False} for o in options]})


def build_menu(menu, split_temperature, name, rows):
    temperatures = [t for t in TEMPERATURES + [NO_TEMPERATURE] if any(k[0] == t for k in rows)]
    sizes = [s for s in list(SIZES) + [SINGLE_SIZE] if any(k[1] == s for k in rows)]
    price = {k: int(v["price_krw"]) for k, v in rows.items()}
    if NO_TEMPERATURE in temperatures and (len(temperatures) > 1 or sizes != [SINGLE_SIZE]):
        fail(f"온도가 없는 메뉴는 단일 사이즈만 가질 수 있다: {menu['menu_id']}")
    if SINGLE_SIZE in sizes and len(sizes) > 1:
        fail(f"'단일'과 다른 사이즈가 섞여 있다: {menu['menu_id']}")

    base = min(price.values())
    s0, t0 = sizes[0], temperatures[0]
    temperature_extra = {t: price[(t, s0)] - min(price[(x, s0)] for x in temperatures) for t in temperatures}
    size_extra = {s: price[(t0, s)] - min(price[(t0, x)] for x in sizes) for s in sizes}
    for (t, s), value in price.items():
        if value != base + temperature_extra[t] + size_extra[s]:
            fail(f"가격을 옵션 합산으로 표현할 수 없다: {menu['menu_id']} {t} {s}")

    groups = []
    if temperatures != [NO_TEMPERATURE]:
        default = next(t for t in temperatures if temperature_extra[t] == 0)
        groups.append({"name": GROUP_TEMPERATURE, "options": [
            {"name": t, "source": t, "extra_price": temperature_extra[t], "is_default": t == default}
            for t in temperatures]})
    if sizes != [SINGLE_SIZE]:
        names = [SIZES[s] for s in sizes]
        default = DEFAULT_SIZE if DEFAULT_SIZE in names else next(SIZES[s] for s in sizes if size_extra[s] == 0)
        groups.append({"name": GROUP_SIZE, "options": [
            {"name": SIZES[s], "source": s, "extra_price": size_extra[s], "is_default": SIZES[s] == default}
            for s in sizes]})
    return {"source_menu_id": menu["menu_id"], "split_temperature": split_temperature, "name": name,
            "base_price": base, "groups": groups, "prices": rows}


# ---------------------------------------------------------------------------
# 3. 고정 ID (mapping/)
# ---------------------------------------------------------------------------

# 첫 열이 DB ID, 원본 쪽 키 열이 그다음이고, 뒤쪽 열은 등록한 값(기대 상태)이다.
# 값 열이 있어 원본을 바꾼 뒤 git diff로 무엇이 바뀌는지 볼 수 있다.
MAPPING_FILES = OrderedDict([
    ("cafe", ("cafe.csv", ["cafe_id", "source_cafe_id", "name", "address", "display_order"])),
    ("category", ("menu_category.csv", ["category_id", "cafe_id", "source_cafe_id", "name", "display_order"])),
    ("menu", ("menu.csv", ["menu_id", "category_id", "source_menu_id", "split_temperature", "name",
                           "base_price", "display_order"])),
    ("group", ("menu_option_group.csv", ["group_id", "menu_id", "source_menu_id", "split_temperature", "name",
                                         "min_select", "max_select", "display_order"])),
    ("option", ("menu_option.csv", ["option_id", "group_id", "source_menu_id", "split_temperature",
                                    "group_name", "name", "extra_price", "is_default", "display_order"])),
])
SALE_COMBINATIONS = ("sale_combination.csv", [
    "source_price_id", "source_menu_id", "menu_id", "temperature_option_id", "size_option_id",
    "price", "needs_reverification", "price_source"])


def mapping_key(kind, row):
    if kind == "cafe":
        return (row["source_cafe_id"],)
    if kind == "category":
        return (row["source_cafe_id"], row["name"])
    if kind == "menu":
        return (row["source_menu_id"], row["split_temperature"])
    if kind == "group":
        return (row["source_menu_id"], row["split_temperature"], row["name"])
    return (row["source_menu_id"], row["split_temperature"], row["group_name"], row["name"])


ID_COLUMNS = {"cafe": ["cafe_id"], "category": ["category_id", "cafe_id"], "menu": ["menu_id", "category_id"],
              "group": ["group_id", "menu_id"], "option": ["option_id", "group_id"]}


def load_mappings():
    """갱신·검증 모드에서 기존 ID 매핑을 읽는다. 파일이 없거나 형식·ID·참조가 어긋나면 중단한다.
    빠진 매핑을 새 항목으로 보고 ID를 다시 주면 기존 ID가 바뀌므로 절대 이어서 진행하지 않는다."""
    data = {}
    for kind, (file_name, columns) in MAPPING_FILES.items():
        path = os.path.join(MAPPING, file_name)
        where = f"mapping/{file_name}"
        if not os.path.exists(path):
            fail(f"필수 ID 매핑 파일이 없다: {where}. 기존 ID를 다시 만들지 않는다. git에서 복구한다")
        with open(path, encoding="utf-8", newline="") as f:
            records = list(csv.reader(f))
        if not records or records[0] != columns:
            fail(f"{where}의 헤더가 다르다(손상)")
        if len(records) == 1:
            fail(f"{where}에 행이 없다(손상)")
        rows = []
        for line, values in enumerate(records[1:], start=2):
            if len(values) != len(columns):
                fail(f"{where}:{line} 열 수가 다르다(손상)")
            row = dict(zip(columns, values))
            for column in ID_COLUMNS[kind]:
                if not re.fullmatch(r"[1-9][0-9]*", row[column]):
                    fail(f"{where}:{line} {column}가 양의 정수가 아니다: {row[column]!r}")
                row[column] = int(row[column])
            rows.append(row)
        ids = [row[columns[0]] for row in rows]
        duplicated = sorted({i for i in ids if ids.count(i) > 1})
        if duplicated:
            fail(f"{where}에 같은 ID가 여러 번 있다: {duplicated[:5]}")
        keys = [mapping_key(kind, row) for row in rows]
        if len(keys) != len(set(keys)):
            fail(f"{where}에 같은 원본 키가 여러 번 있다")
        data[kind] = rows

    def check_range(kind, row, id_column, cafe_id, where):
        low, high = id_range(kind, cafe_id)
        if not low <= row[id_column] <= high:
            fail(f"{where}의 ID {row[id_column]}가 지점 {cafe_id}의 범위({low}~{high}) 밖이다")

    for row in data["cafe"]:
        approved = CAFES.get(row["source_cafe_id"])
        if approved is None or approved["id"] != row["cafe_id"]:
            fail(f"mapping/cafe.csv의 카페가 승인된 ID와 다르다: {row}")
    category_cafe = {}
    for row in data["category"]:
        approved = CAFES.get(row["source_cafe_id"])
        if approved is None or approved["id"] != row["cafe_id"]:
            fail(f"mapping/menu_category.csv의 지점이 맞지 않다: {row}")
        check_range("category", row, "category_id", row["cafe_id"], "mapping/menu_category.csv")
        category_cafe[row["category_id"]] = row["cafe_id"]
    menu_of = {}
    for row in data["menu"]:
        if row["category_id"] not in category_cafe:
            fail(f"mapping/menu.csv가 없는 카테고리를 가리킨다: {row}")
        cafe_id = category_cafe[row["category_id"]]
        check_range("menu", row, "menu_id", cafe_id, "mapping/menu.csv")
        menu_of[row["menu_id"]] = (cafe_id, (row["source_menu_id"], row["split_temperature"]))
    group_of = {}
    for row in data["group"]:
        menu = menu_of.get(row["menu_id"])
        if menu is None or menu[1] != (row["source_menu_id"], row["split_temperature"]):
            fail(f"mapping/menu_option_group.csv가 없는 메뉴나 다른 원본 메뉴를 가리킨다: {row}")
        check_range("group", row, "group_id", menu[0], "mapping/menu_option_group.csv")
        group_of[row["group_id"]] = (menu[0], menu[1] + (row["name"],))
    for row in data["option"]:
        group = group_of.get(row["group_id"])
        if group is None or group[1] != (row["source_menu_id"], row["split_temperature"], row["group_name"]):
            fail(f"mapping/menu_option.csv가 없는 그룹이나 다른 원본 그룹을 가리킨다: {row}")
        check_range("option", row, "option_id", group[0], "mapping/menu_option.csv")
    return data


class IdRegistry:
    """기존 ID 매핑을 유지하고, 새 항목에만 범위 안의 다음 ID를 준다. --init에서는 기존 매핑 없이 시작한다."""

    def __init__(self, mappings):
        self.assigned = {kind: {} for kind in MAPPING_FILES}
        self.used = set()
        for kind, rows in (mappings or {}).items():
            id_column = MAPPING_FILES[kind][1][0]
            for row in rows:
                self.assigned[kind][mapping_key(kind, row)] = row[id_column]
                self.used.add((kind, row[id_column]))
        self.requested = {kind: set() for kind in MAPPING_FILES}

    def get(self, kind, key, cafe_id):
        self.requested[kind].add(key)
        if key in self.assigned[kind]:
            return self.assigned[kind][key]
        low, high = id_range(kind, cafe_id)
        taken = [i for k, i in self.used if k == kind and low <= i <= high]
        new_id = max(taken, default=low - 1) + 1
        if new_id > high:
            fail(f"{kind} ID 범위({low}~{high})를 모두 썼다")
        self.assigned[kind][key] = new_id
        self.used.add((kind, new_id))
        return new_id

    def check_retired(self):
        for kind in ("category", "menu", "group", "option"):
            retired = set(self.assigned[kind]) - self.requested[kind]
            if retired:
                fail(f"mapping에 있으나 원본에서 사라진 {kind}: {sorted(retired)[:5]}. 행을 지우지 않는다. "
                     "README의 '판매 중단' 절차를 따른다")


def assign_ids(categories, mappings):
    registry = IdRegistry(mappings)
    rows = {kind: [] for kind in MAPPING_FILES}
    for source_cafe_id, cafe in CAFES.items():
        # 카페 ID는 승인된 값(CAFES)으로 고정한다. mapping과 다르면 중단한다.
        if registry.assigned["cafe"].get((source_cafe_id,), cafe["id"]) != cafe["id"]:
            fail(f"mapping의 카페 ID가 승인된 ID와 다르다: {source_cafe_id}")
        rows["cafe"].append({"cafe_id": cafe["id"], "source_cafe_id": source_cafe_id, "name": cafe["name"],
                             "address": cafe["address"], "display_order": cafe["display_order"]})

    order_in_cafe = defaultdict(int)
    for (source_cafe_id, category_name), menus in categories.items():
        cafe_id = CAFES[source_cafe_id]["id"]
        order_in_cafe[cafe_id] += 1
        category_id = registry.get("category", (source_cafe_id, category_name), cafe_id)
        rows["category"].append({"category_id": category_id, "cafe_id": cafe_id, "source_cafe_id": source_cafe_id,
                                 "name": category_name, "display_order": order_in_cafe[cafe_id]})
        for menu_order, menu in enumerate(menus, start=1):
            key = (menu["source_menu_id"], menu["split_temperature"])
            menu_id = registry.get("menu", key, cafe_id)
            menu["id"] = menu_id
            rows["menu"].append({"menu_id": menu_id, "category_id": category_id,
                                 "source_menu_id": menu["source_menu_id"],
                                 "split_temperature": menu["split_temperature"], "name": menu["name"],
                                 "base_price": menu["base_price"], "display_order": menu_order})
            for group_order, group in enumerate(menu["groups"], start=1):
                group_id = registry.get("group", key + (group["name"],), cafe_id)
                group["id"] = group_id
                rows["group"].append({"group_id": group_id, "menu_id": menu_id,
                                      "source_menu_id": menu["source_menu_id"],
                                      "split_temperature": menu["split_temperature"], "name": group["name"],
                                      "min_select": 1, "max_select": 1, "display_order": group_order,
                                      "change": None})
                for option_order, option in enumerate(group["options"], start=1):
                    option_id = registry.get("option", key + (group["name"], option["name"]), cafe_id)
                    option["id"] = option_id
                    rows["option"].append({"option_id": option_id, "group_id": group_id,
                                           "source_menu_id": menu["source_menu_id"],
                                           "split_temperature": menu["split_temperature"],
                                           "group_name": group["name"], "name": option["name"],
                                           "extra_price": option["extra_price"],
                                           "is_default": option["is_default"], "display_order": option_order,
                                           "change": None})
    # 추가 옵션은 기본 행(0001)의 ID를 모두 준 뒤 변경분 순서대로 준다. 처음부터 만들어도(--init) 갱신과 같은 ID가 된다.
    for change in EXTRA_OPTION_CHANGES:
        for (source_cafe_id, _), menus in categories.items():
            cafe_id = CAFES[source_cafe_id]["id"]
            for menu in menus:
                key = (menu["source_menu_id"], menu["split_temperature"])
                for index, group in enumerate(menu["extra_groups"]):
                    if group["change"] != change:
                        continue
                    group_order = len(menu["groups"]) + index + 1
                    group_id = registry.get("group", key + (group["name"],), cafe_id)
                    rows["group"].append({"group_id": group_id, "menu_id": menu["id"],
                                          "source_menu_id": menu["source_menu_id"],
                                          "split_temperature": menu["split_temperature"], "name": group["name"],
                                          "min_select": group["min_select"], "max_select": group["max_select"],
                                          "display_order": group_order, "change": change})
                    for option_order, option in enumerate(group["options"], start=1):
                        option_id = registry.get("option", key + (group["name"], option["name"]), cafe_id)
                        rows["option"].append({"option_id": option_id, "group_id": group_id,
                                               "source_menu_id": menu["source_menu_id"],
                                               "split_temperature": menu["split_temperature"],
                                               "group_name": group["name"], "name": option["name"],
                                               "extra_price": option["extra_price"],
                                               "is_default": option["is_default"], "display_order": option_order,
                                               "change": change})
    registry.check_retired()
    return rows


def sale_combinations(categories):
    result = []
    for menus in categories.values():
        for menu in menus:
            by_source = {}
            for group in menu["groups"]:
                for option in group["options"]:
                    by_source[(group["name"], option["source"])] = option
            for (temperature, size), row in menu["prices"].items():
                t = by_source.get((GROUP_TEMPERATURE, temperature))
                s = by_source.get((GROUP_SIZE, size))
                price = menu["base_price"] + (t["extra_price"] if t else 0) + (s["extra_price"] if s else 0)
                if price != int(row["price_krw"]):
                    fail(f"변환한 가격이 원본과 다르다: {row['price_id']}")
                verified = row["source"].startswith(VERIFIED_PRICE_SOURCES)
                result.append({"source_price_id": row["price_id"], "source_menu_id": menu["source_menu_id"],
                               "menu_id": menu["id"], "temperature_option_id": t["id"] if t else "",
                               "size_option_id": s["id"] if s else "", "price": price,
                               "needs_reverification": "N" if verified else "Y", "price_source": row["source"]})
    return sorted(result, key=lambda r: r["source_price_id"])


# ---------------------------------------------------------------------------
# 4. 검증
# ---------------------------------------------------------------------------

def validate(rows):
    for row in rows["cafe"]:
        check_length("cafe", row["name"])
        check_length("address", row["address"])
    unique = defaultdict(set)
    for kind, parent, length in (("category", "cafe_id", "category"), ("menu", "category_id", "menu"),
                                 ("group", "menu_id", "group"), ("option", "group_id", "option")):
        for row in rows[kind]:
            check_length(length, row["name"])
            # UNIQUE는 utf8mb4_0900_ai_ci(대소문자 무시)다. 여기서는 대소문자만 확인하고 나머지는 DB가 막는다.
            key = (row[parent], row["name"].casefold())
            if key in unique[kind]:
                fail(f"같은 부모 안에서 이름이 겹친다({kind}): {row}")
            unique[kind].add(key)
    for kind, column in (("cafe", "cafe_id"), ("category", "category_id"), ("menu", "menu_id"),
                         ("group", "group_id"), ("option", "option_id")):
        ids = [row[column] for row in rows[kind]]
        if len(ids) != len(set(ids)):
            fail(f"{kind} ID 중복")
        if max(ids) >= SAMPLE_ID_START:
            fail(f"{kind} ID가 샘플 전용 범위(900000 이상)에 들어갔다")


def check_length(kind, value):
    if len(value) > MAX_LENGTH[kind]:
        fail(f"{kind} 길이 {MAX_LENGTH[kind]}자 초과: {value}")


def cross_check_form(categories, menus):
    """수집양식_8.3 시트(옵션 한 줄 = 한 행)와 대조한다. 나눈 메뉴, 제외 메뉴, 등록하지 않는 추가 옵션은 비교하지 않는다."""
    form = defaultdict(lambda: {"rows": []})
    for row in read_csv("수집양식_8.3.csv"):
        source_cafe_id = FORM_CAFES.get(row["지점"]) or fail(f"수집양식의 알 수 없는 지점: {row['지점']}")
        entry = form[(source_cafe_id, row["카테고리"], row["메뉴"])]
        entry["category_order"] = int(row["카테고리 순서"])
        entry["base_price"] = int(row["기본 가격"])
        if row["옵션 그룹"] in (GROUP_TEMPERATURE, GROUP_SIZE):
            entry["rows"].append((row["옵션 그룹"], int(row["최소 선택"]), int(row["최대 선택"]), row["옵션"],
                                  int(row["추가 가격"]), row["기본값"] == "Y"))
    problems = []
    missing = []
    compared = 0
    category_orders = {}
    for (source_cafe_id, category), final_menus in categories.items():
        category_orders.setdefault(source_cafe_id, []).append(category)
        for menu in final_menus:
            if menu["split_temperature"]:
                continue
            entry = form.get((source_cafe_id, category, menu["name"]))
            if entry is None:
                # 수집양식을 고치지 않고 정규화 시트에만 추가한 메뉴. 값이 다른 것은 아니므로 알리기만 한다.
                missing.append(menu["source_menu_id"])
                continue
            compared += 1
            expected = sorted((g["name"], 1, 1, o["name"], o["extra_price"], o["is_default"])
                              for g in menu["groups"] for o in g["options"])
            if entry["base_price"] != menu["base_price"] or sorted(entry["rows"]) != expected:
                problems.append(f"수집양식과 다름: {menu['source_menu_id']} {entry['base_price']} {sorted(entry['rows'])}"
                                f" ≠ {menu['base_price']} {expected}")
            if category_orders[source_cafe_id].index(category) + 1 != entry["category_order"]:
                problems.append(f"카테고리 순서가 수집양식과 다름: {source_cafe_id} {category}")
    if problems:
        fail("수집양식_8.3 대조 실패:\n  " + "\n  ".join(problems[:20]))
    print(f"수집양식_8.3 대조: 메뉴 {compared}개 일치"
          + (f", 수집양식에 없는 메뉴 {len(missing)}개(비교 안 함): {missing[:10]}" if missing else ""))


# ---------------------------------------------------------------------------
# 5. 출력
# ---------------------------------------------------------------------------

def csv_text(columns, rows):
    rows = [{k: ("Y" if v else "N") if isinstance(v, bool) else v for k, v in row.items()} for row in rows]
    out = io.StringIO()
    writer = csv.DictWriter(out, fieldnames=columns, extrasaction="ignore", lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    return out.getvalue()


def sql_value(value):
    if value is None:
        return "NULL"
    if isinstance(value, bool):
        return "TRUE" if value else "FALSE"
    if isinstance(value, int):
        return str(value)
    return "'" + value.replace("\\", "\\\\").replace("'", "''") + "'"


def insert(table, columns, rows, comparisons):
    values = ",\n".join("  ROW(" + ", ".join(sql_value(row[c]) for c in columns) + ")" for row in rows)
    column_list = ", ".join(columns)
    same = "\n    AND ".join(comparisons)
    return (f"INSERT INTO {table} ({column_list})\n"
            f"SELECT {', '.join('v.' + c for c in columns)}\n"
            f"FROM (VALUES\n{values}\n) AS v ({column_list})\n"
            f"WHERE NOT EXISTS (\n  SELECT 1 FROM {table} t\n  WHERE {same});\n")


# 같은 행인지 판단할 때 문자열은 바이트로 비교한다. 열의 Collation(utf8mb4_0900_ai_ci)으로 비교하면
# 'ICE'와 'ice'처럼 표시값이 다른 행을 같은 행으로 보고 건너뛴다. NULL끼리는 <=>로 같은 값으로 본다.
# 이름의 UNIQUE 충돌은 바꾸지 않은 DB 제약(열의 Collation)이 판단한다.
STRING_COLUMNS = {"name", "address"}


def same_row(columns):
    return [f"CAST(t.{c} AS BINARY) <=> CAST(v.{c} AS BINARY)" if c in STRING_COLUMNS else f"t.{c} = v.{c}"
            for c in columns]


GROUP_COLUMNS = ["id", "menu_id", "name", "min_select", "max_select", "display_order"]
OPTION_COLUMNS = ["id", "group_id", "name", "extra_price", "is_default", "display_order", "is_active"]


def db_groups(rows):
    return [{"id": r["group_id"], "menu_id": r["menu_id"], "name": r["name"], "min_select": r["min_select"],
             "max_select": r["max_select"], "display_order": r["display_order"]} for r in rows]


def db_options(rows):
    return [{"id": r["option_id"], "group_id": r["group_id"], "name": r["name"], "extra_price": r["extra_price"],
             "is_default": r["is_default"], "display_order": r["display_order"], "is_active": True} for r in rows]


def base_rows(rows):
    """0001에 들어가는 행(추가 옵션 제외)"""
    return {kind: [r for r in items if r.get("change") is None] for kind, items in rows.items()}


def extra_change_sql(change, rows):
    """추가 옵션 변경분 SQL. EXTRA_OPTION_CHANGES의 한 파일에 속한 그룹·옵션만 넣는다."""
    groups = [r for r in rows["group"] if r.get("change") == change]
    options = [r for r in rows["option"] if r.get("change") == change]
    names = ", ".join(OrderedDict.fromkeys(g["name"] for g in groups))
    per_cafe = OrderedDict()
    for g in groups:
        cafe = CAFES[next(k for k, v in CAFES.items() if v["id"] == g["group_id"] // 10000)]["name"]
        per_cafe.setdefault(cafe, [0, 0])[0] += 1
    for o in options:
        cafe = CAFES[next(k for k, v in CAFES.items() if v["id"] == o["option_id"] // 100000)]["name"]
        per_cafe.setdefault(cafe, [0, 0])[1] += 1
    counts = "\n".join(f"--   {cafe}: 그룹 {g}, 옵션 {o}" for cafe, (g, o) in per_cafe.items())
    header = f"""-- 카페·메뉴 추가 옵션 등록 ({names})
--
-- 이 파일은 tools/generate.py가 승인 범위(EXTRA_OPTION_CHANGES)와 원본 시트로 만든다. 직접 고치지 않는다.
-- 이 파일의 무결성은 changes/checksums.csv의 SHA-256으로 확인한다(python tools/generate.py --check).
-- 방법과 근거: backend/sql/cafe-menu-data/README.md
--
-- 등록 수량: 옵션 그룹 {len(groups)}, 옵션 {len(options)} (모두 선택 그룹, 기본값 없음)
{counts}
--
-- 0001-initial-load.sql을 적용한 DB에 적용한다. 기존 행(메뉴, 온도·사이즈 옵션, 주문 이력)은 바꾸지 않고
-- 새 그룹·옵션만 추가한다. 0001이 없으면 메뉴 FK 오류로 중단되고 아무것도 반영되지 않는다.
--
-- 동작 (0001과 같다)
--   - 전체를 하나의 트랜잭션으로 적재한다. 마지막 COMMIT 전에 오류가 나면 아무것도 반영되지 않는다.
--   - 모든 컬럼이 같은 행이 이미 있으면 건너뛴다. 다시 실행해도 아무것도 바뀌지 않는다.
--   - 같은 ID(PK)나 같은 이름(UNIQUE)을 가진 다른 행이 있으면 Duplicate entry 오류로 중단한다.
--
-- 반드시 오류에서 멈추는 방식으로 실행한다(mysql 클라이언트는 --force 없이, IDE는 "오류 시 중단").

START TRANSACTION;

"""
    body = "\n".join([
        insert("menu_option_group", GROUP_COLUMNS, db_groups(groups), same_row(GROUP_COLUMNS)),
        insert("menu_option", OPTION_COLUMNS, db_options(options), same_row(OPTION_COLUMNS)),
    ])
    return header + body + "\nCOMMIT;\n"


def initial_load_sql(rows, combination_count, source_sha256):
    def as_db(kind, renames):
        return [dict({new: row[old] for old, new in renames.items()}) for row in rows[kind]]

    cafe = as_db("cafe", {"cafe_id": "id", "name": "name", "address": "address",
                          "display_order": "display_order"})
    for row in cafe:
        row["is_active"] = True
    category = as_db("category", {"category_id": "id", "cafe_id": "cafe_id", "name": "name",
                                  "display_order": "display_order"})
    for row in category:
        row["is_active"] = True
    menu = as_db("menu", {"menu_id": "id", "category_id": "category_id", "name": "name",
                          "base_price": "base_price", "display_order": "display_order"})
    for row in menu:
        row["is_active"] = True
    group = as_db("group", {"group_id": "id", "menu_id": "menu_id", "name": "name", "min_select": "min_select",
                            "max_select": "max_select", "display_order": "display_order"})
    option = as_db("option", {"option_id": "id", "group_id": "group_id", "name": "name",
                              "extra_price": "extra_price", "is_default": "is_default",
                              "display_order": "display_order"})
    for row in option:
        row["is_active"] = True

    eq = same_row
    header = f"""-- 카페·메뉴 실데이터 최초 등록 (지점 3곳)
--
-- 이 파일은 tools/generate.py가 만든다. 직접 고치지 않는다.
-- 원본: source/SOURCE.txt (Excel SHA-256 {source_sha256})
-- 이 파일의 무결성은 changes/checksums.csv의 SHA-256으로 확인한다(python tools/generate.py --check).
-- 방법과 근거: backend/sql/cafe-menu-data/README.md
--
-- 등록 수량: 카페 {len(cafe)}, 카테고리 {len(category)}, 메뉴 {len(menu)}, 옵션 그룹 {len(group)}, 옵션 {len(option)}
--           (원본 판매 조합 {combination_count}개를 온도·사이즈 옵션의 합산으로 표현)
--
-- 동작 (개발용 샘플 SQL과 같다, cafe-menu-schema.md 8.1)
--   - 전체를 하나의 트랜잭션으로 적재한다. 마지막 COMMIT 전에 오류가 나면 아무것도 반영되지 않는다.
--   - 모든 컬럼이 같은 행이 이미 있으면 건너뛴다. 다시 실행해도 아무것도 바뀌지 않는다.
--     같은 행인지는 문자열을 바이트 단위로 비교해 판단한다. 대소문자, 악센트, 전각 문자처럼
--     열의 Collation(utf8mb4_0900_ai_ci)에서 같게 취급되는 차이도 다른 값으로 본다.
--   - 같은 ID(PK)나 같은 이름(UNIQUE, 열의 Collation 기준)을 가진 다른 행이 있으면 Duplicate entry 오류로 중단한다.
--     기존 데이터(샘플, 주문 이력 포함)는 수정하지 않는다.
--
-- 반드시 오류에서 멈추는 방식으로 실행한다.
--   - mysql 클라이언트: 기본 동작이 첫 오류에서 종료다. --force를 쓰지 않는다.
--   - IDE의 DB 도구: "오류 시 중단"으로 실행한다.
--
-- ID는 지점별 고정 범위다(지점 n: 카테고리 n001~, 메뉴 n101~, 그룹 n1001~, 옵션 n10001~).
-- 원본 ID와의 관계는 mapping/*.csv에 있다.

START TRANSACTION;

"""
    body = "\n".join([
        insert("cafe", ["id", "name", "address", "display_order", "is_active"], cafe,
               eq(["id", "name", "address", "display_order", "is_active"])),
        insert("menu_category", ["id", "cafe_id", "name", "display_order", "is_active"], category,
               eq(["id", "cafe_id", "name", "display_order", "is_active"])),
        insert("menu", ["id", "category_id", "name", "base_price", "display_order", "is_active"], menu,
               eq(["id", "category_id", "name", "base_price", "display_order", "is_active"])),
        insert("menu_option_group", ["id", "menu_id", "name", "min_select", "max_select", "display_order"], group,
               eq(["id", "menu_id", "name", "min_select", "max_select", "display_order"])),
        insert("menu_option", ["id", "group_id", "name", "extra_price", "is_default", "display_order", "is_active"],
               option, eq(["id", "group_id", "name", "extra_price", "is_default", "display_order", "is_active"])),
    ])
    return header + body + "\nCOMMIT;\n"


def source_sha256():
    with open(os.path.join(SOURCE, "SOURCE.txt"), encoding="utf-8") as f:
        for line in f:
            if line.startswith("sha256:"):
                return line.split(":", 1)[1].strip()
    fail("source/SOURCE.txt에 sha256이 없다")


def file_sha256(path):
    """줄바꿈을 LF로 맞춘 내용의 SHA-256. 체크아웃 설정(CRLF)과 무관하게 같은 값이 나온다."""
    with open(path, "rb") as f:
        return hashlib.sha256(f.read().replace(b"\r\n", b"\n")).hexdigest()


def id_record_name(kind):
    """checksums.csv에서 ID 매핑 기록의 이름. 예: mapping/menu.csv:ids"""
    return f"mapping/{MAPPING_FILES[kind][0]}:ids"


def id_record_sha256(kind, rows):
    """ID 매핑 파일에서 'DB ID ↔ 원본 키' 관계만 뽑은 SHA-256. 가격·순서 같은 값은 넣지 않는다(정상 갱신으로 바뀐다).
    행 하나가 빠지거나 ID가 바뀌면 값이 달라진다."""
    id_column = MAPPING_FILES[kind][1][0]
    lines = sorted("\t".join([str(row[id_column])] + list(mapping_key(kind, row))) for row in rows)
    return hashlib.sha256("\n".join(lines).encode("utf-8")).hexdigest()


ID_RECORDS = {id_record_name(kind): kind for kind in MAPPING_FILES}


def read_checksums():
    with open(CHECKSUMS, encoding="utf-8", newline="") as f:
        records = list(csv.reader(f))
    if not records or records[0] != CHECKSUM_COLUMNS:
        fail("changes/checksums.csv의 헤더가 다르다(손상)")
    entries = OrderedDict()
    for line, values in enumerate(records[1:], start=2):
        if (len(values) != len(CHECKSUM_COLUMNS)
                or not (CHANGE_FILE.fullmatch(values[0]) or values[0] in ID_RECORDS)
                or not re.fullmatch(r"[0-9a-f]{64}", values[1]) or values[0] in entries):
            fail(f"changes/checksums.csv:{line}이 잘못되었다(손상)")
        entries[values[0]] = {"sha256": values[1], "source_sha256": values[2]}
    return entries


def verify_mapping_records(entries, mappings):
    """갱신 입력(지금의 mapping/)과 따로 기록한 'DB ID ↔ 원본 키' 관계가 그대로인지 확인한다.
    매핑 파일 안에서 행이 빠지거나 ID가 바뀌면 새 항목으로 보고 ID를 다시 주게 되므로 중단한다."""
    for kind, (file_name, _) in MAPPING_FILES.items():
        entry = entries.get(id_record_name(kind))
        if entry is None:
            fail(f"changes/checksums.csv에 {id_record_name(kind)} 기록이 없다(손상)")
        if id_record_sha256(kind, mappings[kind]) != entry["sha256"]:
            fail(f"mapping/{file_name}의 ID·원본 키가 기록과 다르다(기존 행 누락, ID 변경 또는 직접 추가). "
                 "git에서 복구한다. 기존 ID를 다시 만들지 않는다")


def verify_changes():
    """changes/의 SQL 파일이 모두 규칙에 맞는 이름이고 checksums.csv에 기록되어 있으며 SHA-256이 같은지 확인한다.
    파일 안의 헤더는 보지 않는다. 비거나, 본문이나 헤더가 지워지거나, 일부가 바뀐 파일은 모두 해시가 달라진다."""
    if not os.path.exists(CHECKSUMS):
        fail("changes/checksums.csv가 없다. 최초 생성이면 산출물이 하나도 없는 상태에서 --init으로 실행한다")
    entries = read_checksums()
    initial = entries.get(INITIAL_LOAD_NAME)
    if initial is None or not re.fullmatch(r"[0-9a-f]{64}", initial["source_sha256"]):
        fail("changes/checksums.csv에 0001-initial-load.sql과 그 원본의 SHA-256이 없다(손상)")
    sql_files = sorted(n for n in os.listdir(CHANGES) if n.lower().endswith(".sql"))
    unsupported = [n for n in sql_files if not CHANGE_FILE.fullmatch(n)]
    if unsupported:
        fail(f"지원하지 않는 변경분 파일명: {unsupported}. 파일명 규칙: {CHANGE_FILE_RULE}")
    unregistered = [n for n in sql_files if n not in entries]
    if unregistered:
        fail(f"체크섬이 기록되지 않은 변경분이 있다: {unregistered}. 검토한 뒤 --register로 기록한다")
    for name, entry in entries.items():
        if name in ID_RECORDS:
            continue
        path = os.path.join(CHANGES, name)
        if not os.path.exists(path):
            fail(f"checksums.csv에 있는 변경분이 없다: changes/{name}")
        if file_sha256(path) != entry["sha256"]:
            fail(f"changes/{name}이 기록된 SHA-256과 다르다(손상 또는 직접 수정). git에서 복구한다. "
                 "이미 적용한 변경분은 고치지 않고 새 변경분으로 바로잡는다")
    return entries


def checksums_text(entries):
    out = io.StringIO()
    writer = csv.writer(out, lineterminator="\n")
    writer.writerow(CHECKSUM_COLUMNS)
    for name, entry in entries.items():
        writer.writerow([name, entry["sha256"], entry["source_sha256"]])
    return out.getvalue()


def read_text(path):
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8", newline="") as f:
        return f.read().replace("\r\n", "\n")


def write_files(files):
    for path, text in files.items():
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
    print("작성: " + ", ".join(os.path.relpath(p, ROOT) for p in files))


def outputs(mappings, cross_check):
    menus, prices = load_source()
    categories = build_catalog(menus, prices)
    rows = assign_ids(categories, mappings)
    validate(rows)
    if cross_check:
        # 수집양식_8.3은 최초 원본과 함께 만든 시트라 최초 원본에서만 대조한다.
        cross_check_form(categories, menus)
    combinations = sale_combinations(categories)
    files = OrderedDict()
    for kind, (file_name, columns) in MAPPING_FILES.items():
        files[os.path.join(MAPPING, file_name)] = csv_text(columns, rows[kind])
    files[os.path.join(MAPPING, SALE_COMBINATIONS[0])] = csv_text(SALE_COMBINATIONS[1], combinations)
    base = base_rows(rows)
    initial_load = initial_load_sql(base, len(combinations), source_sha256())
    extra_changes = OrderedDict((change, extra_change_sql(change, rows)) for change in EXTRA_OPTION_CHANGES)
    summary = {
        "cafe": len(rows["cafe"]), "category": len(rows["category"]), "menu": len(rows["menu"]),
        "group": len(base["group"]), "option": len(base["option"]),
        "extra_group": len(rows["group"]) - len(base["group"]), "extra_option": len(rows["option"]) - len(base["option"]),
        "sale_combination": len(combinations),
        "needs_reverification": sum(1 for c in combinations if c["needs_reverification"] == "Y"),
    }
    return files, initial_load, extra_changes, summary, rows


def id_records(rows):
    return OrderedDict((id_record_name(kind), {"sha256": id_record_sha256(kind, rows[kind]), "source_sha256": ""})
                       for kind in MAPPING_FILES)


def print_summary(summary):
    print(", ".join(f"{k} {v}" for k, v in summary.items()))


def run_init():
    """최초 생성. 매핑, 판매 조합, 변경분 SQL, 체크섬이 하나도 없을 때만 실행한다."""
    candidates = [os.path.join(MAPPING, name) for name, _ in list(MAPPING_FILES.values()) + [SALE_COMBINATIONS]]
    candidates.append(CHECKSUMS)
    if os.path.isdir(CHANGES):
        candidates += [os.path.join(CHANGES, n) for n in sorted(os.listdir(CHANGES)) if n.lower().endswith(".sql")]
    existing = [os.path.relpath(p, ROOT) for p in candidates if os.path.exists(p)]
    if existing:
        fail(f"--init은 기존 산출물이 하나도 없을 때만 실행한다. 이미 있다: {existing}. "
             "기존 데이터를 갱신할 때는 옵션 없이 실행한다")
    files, initial_load, extra_changes, summary, rows = outputs(None, cross_check=True)
    print_summary(summary)
    files[INITIAL_LOAD] = initial_load
    entries = OrderedDict([(INITIAL_LOAD_NAME, {
        "sha256": hashlib.sha256(initial_load.encode("utf-8")).hexdigest(), "source_sha256": source_sha256()})])
    entries.update(id_records(rows))
    for change, text in extra_changes.items():
        files[os.path.join(CHANGES, change)] = text
        entries[change] = {"sha256": hashlib.sha256(text.encode("utf-8")).hexdigest(), "source_sha256": ""}
    files[CHECKSUMS] = checksums_text(entries)
    write_files(files)


def run_update(check):
    """갱신(check=False)과 검증(check=True). 모든 확인을 마친 뒤에만 mapping/과 ID 기록을 쓴다. 0001은 쓰지 않는다."""
    entries = verify_changes()
    same_source = entries[INITIAL_LOAD_NAME]["source_sha256"] == source_sha256()
    mappings = load_mappings()
    verify_mapping_records(entries, mappings)
    files, initial_load, extra_changes, summary, rows = outputs(mappings, cross_check=same_source)
    print_summary(summary)
    # 기존 'DB ID ↔ 원본 키'가 새 매핑에 모두 그대로 있어야 한다(새 항목 추가만 허용).
    for kind in MAPPING_FILES:
        id_column = MAPPING_FILES[kind][1][0]
        new = {mapping_key(kind, row): row[id_column] for row in rows[kind]}
        for row in mappings[kind]:
            if new.get(mapping_key(kind, row)) != row[id_column]:
                fail(f"기존 ID가 바뀌는 갱신이다: {MAPPING_FILES[kind][0]} {mapping_key(kind, row)}")
    updated = OrderedDict(entries)
    updated.update(id_records(rows))
    if updated != entries:
        files[CHECKSUMS] = checksums_text(updated)
    if same_source:
        if read_text(INITIAL_LOAD) != initial_load:
            fail("0001을 만든 원본과 같은 원본에서 다시 만든 0001이 저장소의 0001과 다르다. "
                 "0001은 덮어쓰지 않는다. 변환 규칙을 바꿨다면 변경분 SQL로 반영한다")
    else:
        print("원본이 0001-initial-load.sql을 만든 원본과 다르다(정상적인 원본 버전 변경). "
              "0001은 그대로 두고 mapping만 다룬다")
    for change, text in extra_changes.items():
        path = os.path.join(CHANGES, change)
        existing = read_text(path)
        if existing is None:
            if check:
                fail(f"승인한 추가 옵션 변경분이 없다: changes/{change}. 갱신(옵션 없이 실행)으로 만든 뒤 검토하고 --register로 기록한다")
            files[path] = text
            print(f"추가 옵션 변경분을 만들었다: changes/{change}. 검토한 뒤 --register로 기록한다")
        elif same_source and existing != text:
            fail(f"다시 만든 changes/{change}가 저장소의 파일과 다르다. 적용한 변경분은 고치지 않는다. "
                 "범위나 값을 바꾸려면 새 변경분으로 추가한다")
    if check:
        different = [os.path.relpath(p, ROOT) for p, text in files.items() if read_text(p) != text]
        if different:
            fail("다시 만든 결과가 저장소와 다르다: " + ", ".join(different))
        print("변경분 SQL의 체크섬과 매핑이 모두 맞다")
        return
    write_files(files)


def run_register(argument):
    """직접 작성한 변경분 SQL의 SHA-256을 기록한다. 이미 기록된 파일은 다시 기록하지 않는다."""
    name = os.path.basename(argument)
    path = os.path.join(CHANGES, name)
    # 넘긴 경로가 changes/ 안의 그 파일 자체여야 한다. 다른 폴더의 같은 이름 파일을 changes/의 파일로 바꿔 기록하지 않는다.
    if not os.path.isfile(argument):
        fail(f"등록할 파일이 없다: {argument}")
    if not os.path.isfile(path) or not os.path.samefile(argument, path):
        fail(f"등록할 수 있는 것은 changes/ 안의 변경분 SQL이다. 넘긴 경로: {argument}")
    if not CHANGE_FILE.fullmatch(name):
        fail(f"지원하지 않는 변경분 파일명: {name}. 파일명 규칙: {CHANGE_FILE_RULE}")
    if name == INITIAL_LOAD_NAME:
        fail("0001-initial-load.sql은 --init으로만 기록한다")
    if not os.path.exists(CHECKSUMS):
        fail("changes/checksums.csv가 없다")
    entries = read_checksums()
    if name in entries:
        fail(f"changes/{name}은 이미 기록되어 있다. 적용한 변경분은 고치지 않는다")
    entries[name] = {"sha256": file_sha256(path), "source_sha256": ""}
    with open(CHECKSUMS, "rb") as f:
        original = f.read()
    write_files({CHECKSUMS: checksums_text(entries)})
    try:
        verify_changes()
    except DataError:
        # 다른 변경분이 기록과 다르면 기록을 원래 바이트 그대로 되돌린다.
        with open(CHECKSUMS, "wb") as f:
            f.write(original)
        raise


def main():
    args = sys.argv[1:]
    try:
        if args == ["--init"]:
            run_init()
        elif args in ([], ["--check"]):
            run_update(check=bool(args))
        elif len(args) == 2 and args[0] == "--register":
            run_register(args[1])
        else:
            sys.exit("사용법: python tools/generate.py [--init | --check | --register changes/0002-price-update.sql]")
    except DataError as e:
        sys.exit(f"오류: {e}")


if __name__ == "__main__":
    main()
