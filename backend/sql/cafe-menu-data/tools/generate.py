"""카페·메뉴 원본 CSV(source/)를 등록 SQL과 ID 매핑으로 변환한다.

표준 라이브러리만 쓴다. 같은 입력이면 항상 같은 결과를 만든다.

사용법 (backend/sql/cafe-menu-data에서):
    python tools/generate.py           # mapping/과 changes/0001-initial-load.sql을 다시 쓴다
    python tools/generate.py --check   # 다시 만든 결과가 저장소의 파일과 같은지만 확인한다(다르면 종료 코드 1)

입력
    source/Cafe.csv, source/Menu.csv, source/MenuPrice.csv  등록 대상(정규화된 시트)
    source/수집양식_8.3.csv                                   대조용. 등록에 쓰지 않는다
    mapping/*.csv                                            이미 정한 DB ID. 있으면 그대로 유지한다
출력
    mapping/*.csv                        원본 ID ↔ DB ID 매핑
    changes/0001-initial-load.sql        최초 등록 SQL

방법과 근거는 backend/sql/cafe-menu-data/README.md.
"""

import csv
import io
import os
import sys
from collections import OrderedDict, defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SOURCE = os.path.join(ROOT, "source")
MAPPING = os.path.join(ROOT, "mapping")
INITIAL_LOAD = os.path.join(ROOT, "changes", "0001-initial-load.sql")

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
    return categories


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


class IdRegistry:
    """저장소의 mapping/을 읽어 이미 정한 ID를 유지하고, 새 항목에만 범위 안의 다음 ID를 준다."""

    def __init__(self):
        self.assigned = {}
        self.used = set()
        for kind, (file_name, columns) in MAPPING_FILES.items():
            path = os.path.join(MAPPING, file_name)
            self.assigned[kind] = {}
            if not os.path.exists(path):
                continue
            with open(path, encoding="utf-8", newline="") as f:
                for row in csv.DictReader(f):
                    self.assigned[kind][mapping_key(kind, row)] = int(row[columns[0]])
                    self.used.add((kind, int(row[columns[0]])))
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


def assign_ids(categories):
    registry = IdRegistry()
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
                                      "min_select": 1, "max_select": 1, "display_order": group_order})
                for option_order, option in enumerate(group["options"], start=1):
                    option_id = registry.get("option", key + (group["name"], option["name"]), cafe_id)
                    option["id"] = option_id
                    rows["option"].append({"option_id": option_id, "group_id": group_id,
                                           "source_menu_id": menu["source_menu_id"],
                                           "split_temperature": menu["split_temperature"],
                                           "group_name": group["name"], "name": option["name"],
                                           "extra_price": option["extra_price"],
                                           "is_default": option["is_default"], "display_order": option_order})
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

    def eq(columns, nullable=()):
        return [f"t.{c} <=> v.{c}" if c in nullable else f"t.{c} = v.{c}" for c in columns]

    header = f"""-- 카페·메뉴 실데이터 최초 등록 (지점 3곳)
--
-- 이 파일은 tools/generate.py가 만든다. 직접 고치지 않는다.
-- 원본: source/SOURCE.txt (Excel SHA-256 {source_sha256})
-- 방법과 근거: backend/sql/cafe-menu-data/README.md
--
-- 등록 수량: 카페 {len(cafe)}, 카테고리 {len(category)}, 메뉴 {len(menu)}, 옵션 그룹 {len(group)}, 옵션 {len(option)}
--           (원본 판매 조합 {combination_count}개를 온도·사이즈 옵션의 합산으로 표현)
--
-- 동작 (개발용 샘플 SQL과 같다, cafe-menu-schema.md 8.1)
--   - 전체를 하나의 트랜잭션으로 적재한다. 마지막 COMMIT 전에 오류가 나면 아무것도 반영되지 않는다.
--   - 모든 컬럼이 같은 행이 이미 있으면 건너뛴다. 다시 실행해도 아무것도 바뀌지 않는다.
--   - 같은 ID(PK)나 같은 이름(UNIQUE)을 가진 다른 행이 있으면 Duplicate entry 오류로 중단한다.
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
               eq(["id", "name", "address", "display_order", "is_active"], nullable=["address"])),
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


def initial_load_is_frozen():
    """최초 등록 SQL이 이미 있고, 그 SQL을 만든 원본(헤더의 SHA-256)이 지금 원본과 다른가."""
    if not os.path.exists(INITIAL_LOAD):
        return False
    with open(INITIAL_LOAD, encoding="utf-8") as f:
        return f"SHA-256 {source_sha256()})" not in f.read(2000)


def outputs(frozen):
    menus, prices = load_source()
    categories = build_catalog(menus, prices)
    rows = assign_ids(categories)
    validate(rows)
    if not frozen:
        # 수집양식_8.3은 최초 원본과 함께 만든 시트라 최초 등록에서만 대조한다.
        cross_check_form(categories, menus)
    combinations = sale_combinations(categories)
    files = OrderedDict()
    for kind, (file_name, columns) in MAPPING_FILES.items():
        files[os.path.join(MAPPING, file_name)] = csv_text(columns, rows[kind])
    files[os.path.join(MAPPING, SALE_COMBINATIONS[0])] = csv_text(SALE_COMBINATIONS[1], combinations)
    if not frozen:
        files[INITIAL_LOAD] = initial_load_sql(rows, len(combinations), source_sha256())
    summary = {
        "cafe": len(rows["cafe"]), "category": len(rows["category"]), "menu": len(rows["menu"]),
        "group": len(rows["group"]), "option": len(rows["option"]), "sale_combination": len(combinations),
        "needs_reverification": sum(1 for c in combinations if c["needs_reverification"] == "Y"),
    }
    return files, summary


def main():
    check = sys.argv[1:] == ["--check"]
    if sys.argv[1:] not in ([], ["--check"]):
        sys.exit("사용법: python tools/generate.py [--check]")
    # 최초 등록 SQL은 만든 원본(헤더의 SHA-256)이 지금 원본과 같을 때만 다시 쓰고 비교한다.
    # 원본이 바뀐 뒤에는 이미 적용한 파일을 바꾸지 않고, mapping의 차이로 changes/000N-*.sql을 작성한다(README).
    try:
        frozen = initial_load_is_frozen()
        if frozen:
            print("원본이 0001-initial-load.sql을 만든 원본과 다르다. 0001은 그대로 두고 mapping만 다룬다")
        files, summary = outputs(frozen)
    except DataError as e:
        sys.exit(f"오류: {e}")
    print(", ".join(f"{k} {v}" for k, v in summary.items()))
    if check:
        different = []
        for path, text in files.items():
            current = None
            if os.path.exists(path):
                with open(path, encoding="utf-8", newline="") as f:
                    current = f.read().replace("\r\n", "\n")
            if current != text:
                different.append(os.path.relpath(path, ROOT))
        if different:
            sys.exit("다시 만든 결과가 저장소와 다르다: " + ", ".join(different))
        print("저장소의 매핑과 SQL이 원본에서 다시 만든 결과와 같다")
        return
    for path, text in files.items():
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
    print("작성: " + ", ".join(os.path.relpath(p, ROOT) for p in files))


if __name__ == "__main__":
    main()
