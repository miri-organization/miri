"""generate.py 회귀 테스트. 표준 라이브러리 unittest만 쓰고, Gradle 빌드와 무관하게 따로 실행한다.

사용법 (backend/sql/cafe-menu-data에서):
    python -m unittest discover -s tools -p "test_*.py" -v

테스트마다 이 폴더(source, mapping, changes, tools)를 임시 폴더에 복사해 그 복사본의 generate.py를 실행한다.
저장소의 파일은 바꾸지 않는다.
"""

import csv
import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
INITIAL_LOAD = os.path.join("changes", "0001-initial-load.sql")
CUSTOM_OPTIONS = os.path.join("changes", "0002-custom-options.sql")
ID_MAPPINGS = ["cafe.csv", "menu_category.csv", "menu.csv", "menu_option_group.csv", "menu_option.csv"]


class GenerateTestCase(unittest.TestCase):

    def setUp(self):
        self.temp = tempfile.mkdtemp(prefix="cafe-menu-data-")
        self.work = os.path.join(self.temp, "cafe-menu-data")
        for name in ("source", "mapping", "changes", "tools"):
            shutil.copytree(os.path.join(ROOT, name), os.path.join(self.work, name),
                            ignore=shutil.ignore_patterns("__pycache__"))

    def tearDown(self):
        shutil.rmtree(self.temp, ignore_errors=True)

    # --- 도구 ---------------------------------------------------------------

    def run_tool(self, *args):
        return subprocess.run([sys.executable, "-I", os.path.join(self.work, "tools", "generate.py"), *args],
                              cwd=self.work, capture_output=True, text=True, encoding="utf-8")

    def path(self, relative):
        return os.path.join(self.work, relative)

    def read_bytes(self, relative):
        with open(self.path(relative), "rb") as f:
            return f.read()

    def write_text(self, relative, text):
        with open(self.path(relative), "w", encoding="utf-8", newline="\n") as f:
            f.write(text)

    def read_text(self, relative):
        with open(self.path(relative), encoding="utf-8", newline="") as f:
            return f.read()

    def snapshot(self):
        """mapping/과 changes/의 모든 파일 내용"""
        result = {}
        for folder in ("mapping", "changes"):
            for name in sorted(os.listdir(self.path(folder))):
                result[f"{folder}/{name}"] = self.read_bytes(os.path.join(folder, name))
        return result

    def assert_fails_without_changes(self, *args, message=None):
        before = self.snapshot()
        result = self.run_tool(*args)
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        if message:
            self.assertIn(message, result.stderr)
        self.assertEqual(self.snapshot(), before, "실패했는데 산출물이 바뀌었다")
        return result

    def assert_succeeds(self, *args):
        result = self.run_tool(*args)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        return result

    def ids(self, file_name):
        with open(self.path(os.path.join("mapping", file_name)), encoding="utf-8", newline="") as f:
            rows = list(csv.reader(f))
        # 첫 열이 DB ID, 둘째 열부터가 원본 쪽 키와 값이다. 키 → ID로 돌려준다.
        header = rows[0]
        key_columns = {"cafe.csv": ["source_cafe_id"], "menu_category.csv": ["source_cafe_id", "name"],
                       "menu.csv": ["source_menu_id", "split_temperature"],
                       "menu_option_group.csv": ["source_menu_id", "split_temperature", "name"],
                       "menu_option.csv": ["source_menu_id", "split_temperature", "group_name", "name"]}[file_name]
        index = [header.index(c) for c in key_columns]
        return {tuple(row[i] for i in index): row[0] for row in rows[1:]}

    def change_source_version(self):
        """정상적인 원본 버전 변경: 추출한 Excel의 SHA-256이 바뀐다."""
        text = self.read_text("source/SOURCE.txt")
        self.write_text("source/SOURCE.txt", text.replace(
            [line for line in text.splitlines() if line.startswith("sha256:")][0], "sha256: " + "f" * 64))

    def add_menu_at_front(self):
        """원본 앞부분(빽다방 커피 카테고리 맨 앞)에 신규 메뉴를 추가한다."""
        with open(self.path("source/Menu.csv"), encoding="utf-8", newline="") as f:
            menus = list(csv.reader(f))
        menus.insert(1, ["PK999", "CAFE001", "커피", "테스트 신메뉴", "HOT|ICE", "", "단일", "테스트", "메뉴목록 수집", ""])
        with open(self.path("source/Menu.csv"), "w", encoding="utf-8", newline="") as f:
            csv.writer(f, lineterminator="\n").writerows(menus)
        with open(self.path("source/MenuPrice.csv"), "a", encoding="utf-8", newline="") as f:
            writer = csv.writer(f, lineterminator="\n")
            writer.writerow(["PRICE99998", "PK999", "CAFE001", "테스트 신메뉴", "HOT", "단일", "2000",
                             "팀원 매장 확인 (테스트)", "2026-12-01", "원본 가격자료 있음", ""])
            writer.writerow(["PRICE99999", "PK999", "CAFE001", "테스트 신메뉴", "ICE", "단일", "2500",
                             "팀원 매장 확인 (테스트)", "2026-12-01", "원본 가격자료 있음", ""])


class InitialLoadIntegrityTests(GenerateTestCase):
    """P2-1: 최초 등록 SQL의 손상을 파일 밖의 체크섬으로 검출한다."""

    def test_check_succeeds_on_committed_files(self):
        result = self.assert_succeeds("--check")
        self.assertIn("변경분 SQL의 체크섬과 매핑이 모두 맞다", result.stdout)

    def test_update_with_same_source_changes_nothing(self):
        before = self.snapshot()
        self.assert_succeeds()
        self.assertEqual(self.snapshot(), before)

    def test_empty_initial_load_fails(self):
        self.write_text(INITIAL_LOAD, "")
        self.assert_fails_without_changes("--check", message="SHA-256과 다르다")
        self.assert_fails_without_changes(message="SHA-256과 다르다")

    def test_initial_load_without_body_fails(self):
        text = self.read_text(INITIAL_LOAD)
        self.write_text(INITIAL_LOAD, text[:text.index("START TRANSACTION;")])
        self.assert_fails_without_changes("--check", message="SHA-256과 다르다")

    def test_initial_load_without_sha_header_fails(self):
        text = self.read_text(INITIAL_LOAD)
        self.write_text(INITIAL_LOAD, "".join(line for line in text.splitlines(keepends=True) if "SHA-256" not in line))
        self.assert_fails_without_changes("--check", message="SHA-256과 다르다")
        # 원본 버전이 바뀐 상황으로 오인해 건너뛰지 않는다.
        self.change_source_version()
        self.assert_fails_without_changes("--check", message="SHA-256과 다르다")
        self.assert_fails_without_changes(message="SHA-256과 다르다")

    def test_partially_changed_body_fails(self):
        text = self.read_text(INITIAL_LOAD)
        self.assertIn("'Tall', 800,", text)
        self.write_text(INITIAL_LOAD, text.replace("'Tall', 800,", "'Tall', 900,", 1))
        self.assert_fails_without_changes("--check", message="SHA-256과 다르다")

    def test_crlf_checkout_is_not_corruption(self):
        text = self.read_text(INITIAL_LOAD)
        with open(self.path(INITIAL_LOAD), "w", encoding="utf-8", newline="\r\n") as f:
            f.write(text)
        self.assert_succeeds("--check")

    def test_missing_checksums_fails(self):
        os.remove(self.path("changes/checksums.csv"))
        self.assert_fails_without_changes("--check", message="checksums.csv가 없다")
        self.assert_fails_without_changes(message="checksums.csv가 없다")

    def test_tampered_checksum_fails(self):
        text = self.read_text("changes/checksums.csv")
        sha = text.splitlines()[1].split(",")[1]
        self.write_text("changes/checksums.csv", text.replace(sha, "0" * 64))
        self.assert_fails_without_changes("--check", message="SHA-256과 다르다")

    def test_source_version_change_keeps_initial_load(self):
        self.change_source_version()
        before = self.read_bytes(INITIAL_LOAD)
        result = self.assert_succeeds()
        self.assertIn("정상적인 원본 버전 변경", result.stdout)
        self.assertEqual(self.read_bytes(INITIAL_LOAD), before)
        self.assert_succeeds("--check")

    def test_unregistered_change_file_fails_until_registered(self):
        self.write_text("changes/0002-test.sql", "START TRANSACTION;\nCOMMIT;\n")
        self.assert_fails_without_changes("--check", message="체크섬이 기록되지 않은 변경분")
        self.assert_succeeds("--register", "changes/0002-test.sql")
        self.assert_succeeds("--check")
        # 기록한 뒤 고치면 손상으로 본다. 이미 기록된 파일은 다시 기록하지 않는다.
        self.write_text("changes/0002-test.sql", "START TRANSACTION;\nSELECT 1;\nCOMMIT;\n")
        self.assert_fails_without_changes("--check", message="SHA-256과 다르다")
        self.assert_fails_without_changes("--register", "changes/0002-test.sql", message="이미 기록")

    def test_init_refuses_when_outputs_exist(self):
        self.assert_fails_without_changes("--init", message="--init은 기존 산출물이 하나도 없을 때만")
        os.remove(self.path("mapping/menu.csv"))
        self.assert_fails_without_changes("--init", message="--init은 기존 산출물이 하나도 없을 때만")


class IdMappingTests(GenerateTestCase):
    """P2-2: 매핑이 없거나 손상되면 ID를 다시 만들지 않고 중단한다."""

    def test_missing_menu_mapping_fails(self):
        os.remove(self.path("mapping/menu.csv"))
        self.add_menu_at_front()
        self.change_source_version()
        self.assert_fails_without_changes(message="필수 ID 매핑 파일이 없다: mapping/menu.csv")
        self.assert_fails_without_changes("--check", message="필수 ID 매핑 파일이 없다")

    def test_any_missing_id_mapping_fails(self):
        for name in ID_MAPPINGS:
            with self.subTest(name=name):
                backup = self.read_bytes(os.path.join("mapping", name))
                os.remove(self.path(os.path.join("mapping", name)))
                self.assert_fails_without_changes(message=f"필수 ID 매핑 파일이 없다: mapping/{name}")
                with open(self.path(os.path.join("mapping", name)), "wb") as f:
                    f.write(backup)

    def test_corrupted_mapping_fails(self):
        cases = {
            "빈 파일": lambda text: "",
            "헤더 손상": lambda text: text.replace("menu_id,", "menu,", 1),
            "열 누락": lambda text: text.replace("\n1101,1001,PK001,,더블에스프레소,1700,1\n",
                                              "\n1101,1001,PK001,,더블에스프레소\n"),
            "정수가 아닌 ID": lambda text: text.replace("\n1101,", "\nX1101,"),
            "잘린 파일": lambda text: text[:len(text) // 2],
        }
        original = self.read_text("mapping/menu.csv")
        for label, corrupt in cases.items():
            with self.subTest(case=label):
                self.write_text("mapping/menu.csv", corrupt(original))
                self.assert_fails_without_changes()
                self.assert_fails_without_changes("--check")
        self.write_text("mapping/menu.csv", original)
        self.assert_succeeds("--check")

    def test_duplicate_or_invalid_ids_fail(self):
        original = self.read_text("mapping/menu.csv")
        cases = {
            "같은 ID 두 번": (original.replace("\n1102,1001,PK002,", "\n1101,1001,PK002,"), "같은 ID가 여러 번"),
            "지점 범위 밖 ID": (original.replace("\n1101,1001,PK001,", "\n1050,1001,PK001,"), "범위"),
            "샘플 범위 ID": (original.replace("\n1101,1001,PK001,", "\n902001,1001,PK001,"), "범위"),
            "없는 카테고리": (original.replace("\n1101,1001,PK001,", "\n1101,1099,PK001,"), "없는 카테고리"),
            "같은 원본 키 두 번": (original.replace("\n1102,1001,PK002,", "\n1102,1001,PK001,"), "같은 원본 키"),
        }
        for label, (text, message) in cases.items():
            with self.subTest(case=label):
                self.write_text("mapping/menu.csv", text)
                self.assert_fails_without_changes(message=message)
        self.write_text("mapping/menu.csv", original)
        option = self.read_text("mapping/menu_option.csv")
        self.write_text("mapping/menu_option.csv", option.replace("\n110002,11002,PK002,", "\n110002,11001,PK002,"))
        self.assert_fails_without_changes(message="다른 원본 그룹")

    def test_new_menu_at_front_keeps_existing_ids(self):
        before = {name: self.ids(name) for name in ID_MAPPINGS}
        initial_load = self.read_bytes(INITIAL_LOAD)
        self.add_menu_at_front()
        self.change_source_version()

        self.assert_succeeds()

        after = {name: self.ids(name) for name in ID_MAPPINGS}
        for name in ID_MAPPINGS:
            for key, value in before[name].items():
                self.assertEqual(after[name].get(key), value, f"{name} {key}의 ID가 바뀌었다")
        new_menu = {k: v for k, v in after["menu.csv"].items() if k not in before["menu.csv"]}
        self.assertEqual(new_menu, {("PK999", ""): "1276"})
        new_options = sorted(v for k, v in after["menu_option.csv"].items() if k not in before["menu_option.csv"])
        # 빽다방 옵션 110235~110253은 0002의 추가 옵션(19개)이 쓴다. 신규 메뉴는 그 다음 ID를 받는다.
        self.assertEqual(new_options, ["110254", "110255"])
        self.assertEqual(self.read_bytes(INITIAL_LOAD), initial_load)
        self.assert_succeeds("--check")

    def test_init_reproduces_approved_ids(self):
        committed = self.snapshot()
        for name in ID_MAPPINGS + ["sale_combination.csv"]:
            os.remove(self.path(os.path.join("mapping", name)))
        for name in ("0001-initial-load.sql", "0002-custom-options.sql", "checksums.csv"):
            os.remove(self.path(os.path.join("changes", name)))

        self.assert_succeeds("--init")

        self.assertEqual(self.snapshot(), committed)
        self.assertEqual(hashlib.sha256(self.read_bytes(INITIAL_LOAD)).hexdigest(),
                         self.read_text("changes/checksums.csv").splitlines()[1].split(",")[1])


class IdRecordTests(GenerateTestCase):
    """2차 검증 P2-1: 형식이 맞는 매핑 파일 안에서 기존 행이 빠지거나 ID가 바뀐 것을 checksums.csv의 ID 기록으로 검출한다."""

    def change_price(self):
        """정상적인 원본 갱신: 가격 하나를 바꾸고 원본 버전을 바꾼다."""
        text = self.read_text("source/MenuPrice.csv")
        self.assertIn("\nPRICE00001,PK001,CAFE001,더블에스프레소,ICE,단일,1700,", text)
        self.write_text("source/MenuPrice.csv", text.replace(
            "\nPRICE00001,PK001,CAFE001,더블에스프레소,ICE,단일,1700,",
            "\nPRICE00001,PK001,CAFE001,더블에스프레소,ICE,단일,1800,"))
        self.change_source_version()

    def remove_line(self, relative, prefix_or_part):
        lines = self.read_text(relative).splitlines(keepends=True)
        kept = [line for line in lines if prefix_or_part not in line]
        self.assertEqual(len(kept), len(lines) - 1, prefix_or_part)
        self.write_text(relative, "".join(kept))

    def test_missing_menu_row_is_detected(self):
        # Codex 재현: 원본 가격을 정상 갱신하고 menu.csv에서 SB076 행을 지우면 3187이 3202로 바뀌었다.
        self.assertEqual(self.ids("menu.csv")[("SB076", "")], "3187")
        self.change_price()
        self.remove_line("mapping/menu.csv", ",SB076,")
        self.assert_fails_without_changes(message="mapping/menu.csv의 ID·원본 키가 기록과 다르다")
        self.assert_fails_without_changes("--check", message="mapping/menu.csv의 ID·원본 키가 기록과 다르다")

    def test_missing_option_row_is_detected(self):
        # Codex 재현: PK001의 ICE 옵션 행을 지우면 110001이 110235로 바뀌었다.
        self.assertEqual(self.ids("menu_option.csv")[("PK001", "", "온도", "ICE")], "110001")
        self.change_price()
        self.remove_line("mapping/menu_option.csv", "110001,11001,PK001,")
        self.assert_fails_without_changes(message="mapping/menu_option.csv의 ID·원본 키가 기록과 다르다")
        self.assert_fails_without_changes("--check", message="mapping/menu_option.csv의 ID·원본 키가 기록과 다르다")

    def test_changed_id_is_detected(self):
        text = self.read_text("mapping/menu_option.csv")
        self.write_text("mapping/menu_option.csv", text.replace("\n110001,11001,PK001,", "\n110999,11001,PK001,"))
        self.assert_fails_without_changes(message="mapping/menu_option.csv의 ID·원본 키가 기록과 다르다")

    def test_removing_id_record_is_detected(self):
        self.remove_line("changes/checksums.csv", "mapping/menu.csv:ids,")
        self.assert_fails_without_changes("--check", message="mapping/menu.csv:ids 기록이 없다")
        # 기록과 매핑을 함께 지워도 다른 기록(옵션 그룹·옵션의 부모 참조)이 맞지 않아 중단된다.
        self.remove_line("mapping/menu.csv", ",SB076,")
        self.assert_fails_without_changes()

    def test_tampered_id_record_is_detected(self):
        text = self.read_text("changes/checksums.csv")
        line = [l for l in text.splitlines() if l.startswith("mapping/menu.csv:ids,")][0]
        self.write_text("changes/checksums.csv", text.replace(line, "mapping/menu.csv:ids," + "0" * 64 + ","))
        self.assert_fails_without_changes("--check", message="기록과 다르다")

    def test_normal_source_update_keeps_ids_and_records(self):
        before_ids = {name: self.ids(name) for name in ID_MAPPINGS}
        checksums = self.read_bytes("changes/checksums.csv")
        self.change_price()
        self.assert_succeeds()
        self.assertEqual({name: self.ids(name) for name in ID_MAPPINGS}, before_ids)
        self.assertEqual(self.read_bytes("changes/checksums.csv"), checksums)
        self.assertIn("\n1101,1001,PK001,,더블에스프레소,1800,1\n", self.read_text("mapping/menu.csv"))
        self.assert_succeeds("--check")

    def test_new_menus_update_records_and_allow_next_update(self):
        before_ids = {name: self.ids(name) for name in ID_MAPPINGS}
        self.add_menu_at_front()
        self.change_source_version()
        self.assert_succeeds()
        self.assert_succeeds("--check")
        first = {name: self.ids(name) for name in ID_MAPPINGS}
        for name in ID_MAPPINGS:
            self.assertEqual({k: v for k, v in first[name].items() if k in before_ids[name]}, before_ids[name])

        # 다음 갱신: 다른 원본 변경(가격)도 정상 처리되고, 첫 갱신에서 생긴 ID도 유지된다.
        self.change_price()
        self.assert_succeeds()
        self.assertEqual({name: self.ids(name) for name in ID_MAPPINGS}, first)
        self.assert_succeeds("--check")
        # 첫 갱신에서 생긴 행을 지워도 검출한다(PK999는 옵션 그룹이 있어 부모 참조 검사에서 먼저 중단된다).
        self.remove_line("mapping/menu.csv", ",PK999,")
        self.assert_fails_without_changes()
        self.assert_fails_without_changes("--check")


class ChangeFileNameTests(GenerateTestCase):
    """2차 검증 P2-2: changes/의 SQL 파일 전체를 검사하고, 규칙에 맞지 않는 이름은 오류로 처리한다."""

    def test_korean_file_name_is_rejected(self):
        self.write_text("changes/0002-가격수정.sql", "START TRANSACTION;\nCOMMIT;\n")
        self.assert_fails_without_changes("--check", message="지원하지 않는 변경분 파일명")
        self.assert_fails_without_changes(message="지원하지 않는 변경분 파일명")
        # --register도 같은 규칙을 쓴다.
        self.assert_fails_without_changes("--register", "changes/0002-가격수정.sql",
                                          message="지원하지 않는 변경분 파일명")

    def test_unsupported_file_names_are_rejected(self):
        for name in ("2-fix.sql", "0002_fix.sql", "0002-fix.SQL", "fix.sql", "0002-fix sql.sql"):
            with self.subTest(name=name):
                self.write_text(os.path.join("changes", name), "START TRANSACTION;\nCOMMIT;\n")
                self.assert_fails_without_changes("--check", message="지원하지 않는 변경분 파일명")
                os.remove(self.path(os.path.join("changes", name)))
        self.assert_succeeds("--check")

    def test_deleted_registered_change_is_detected(self):
        self.write_text("changes/0002-price-update.sql", "START TRANSACTION;\nCOMMIT;\n")
        self.assert_succeeds("--register", "changes/0002-price-update.sql")
        self.assert_succeeds("--check")
        os.remove(self.path("changes/0002-price-update.sql"))
        self.assert_fails_without_changes("--check", message="checksums.csv에 있는 변경분이 없다")


class RegisterPathTests(GenerateTestCase):
    """2차 검증 P3: --register에 넘긴 경로가 changes/ 안의 그 파일이어야 한다."""

    def setUp(self):
        super().setUp()
        self.write_text("changes/0002-fix.sql", "-- changes 안의 파일\n")
        self.outside = os.path.join(self.temp, "outside")
        os.makedirs(self.outside)
        with open(os.path.join(self.outside, "0002-fix.sql"), "w", encoding="utf-8", newline="\n") as f:
            f.write("-- 외부 파일\n")

    def recorded(self, name):
        return [line.split(",")[1] for line in self.read_text("changes/checksums.csv").splitlines()
                if line.startswith(name + ",")]

    def test_registers_file_inside_changes(self):
        self.assert_succeeds("--register", self.path("changes/0002-fix.sql"))
        self.assertEqual(self.recorded("0002-fix.sql"),
                         [hashlib.sha256(self.read_bytes("changes/0002-fix.sql")).hexdigest()])
        self.assert_succeeds("--check")

    def test_rejects_same_name_outside_changes(self):
        self.assert_fails_without_changes("--register", os.path.join(self.outside, "0002-fix.sql"),
                                          message="changes/ 안의 변경분 SQL")
        self.assertEqual(self.recorded("0002-fix.sql"), [])

    def test_rejects_same_name_in_missing_directory(self):
        self.assert_fails_without_changes("--register", os.path.join(self.temp, "nowhere", "0002-fix.sql"),
                                          message="등록할 파일이 없다")

    def test_rejects_registering_twice_or_initial_load(self):
        self.assert_succeeds("--register", "changes/0002-fix.sql")
        self.assert_fails_without_changes("--register", "changes/0002-fix.sql", message="이미 기록")
        self.assert_fails_without_changes("--register", "changes/0001-initial-load.sql", message="--init으로만")


if __name__ == "__main__":
    unittest.main()


class ExtraOptionTests(GenerateTestCase):
    """추가 옵션(샷·시럽·우유 변경·원두): 0001과 분리된 변경분, 원본을 좁히기만 하는 승인 범위."""

    APPROVED_MILK = '("우유 변경", ["PK004", "PK024", "MG007", "MG010"], None)'
    APPROVED_SB023 = '("원두", ["SB023"], ["1/2디카페인"])'

    def patch_tool(self, old, new):
        text = self.read_text("tools/generate.py")
        self.assertEqual(text.count(old), 1, old)
        self.write_text("tools/generate.py", text.replace(old, new))

    def source_rows(self, file_name):
        with open(self.path(os.path.join("source", file_name)), encoding="utf-8", newline="") as f:
            return list(csv.DictReader(f))

    def mapping_rows(self, file_name):
        with open(self.path(os.path.join("mapping", file_name)), encoding="utf-8", newline="") as f:
            return list(csv.DictReader(f))

    def test_extra_options_are_mapped_but_not_in_initial_load(self):
        initial = self.read_text(INITIAL_LOAD)
        custom = self.read_text(CUSTOM_OPTIONS)
        for name in ("샷 추가", "시럽 추가", "우유 변경", "원두"):
            self.assertNotIn(f"'{name}'", initial)
            self.assertIn(f"'{name}'", custom)
        groups = [r for r in self.mapping_rows("menu_option_group.csv") if r["name"] not in ("온도", "사이즈")]
        options = [r for r in self.mapping_rows("menu_option.csv") if r["group_name"] not in ("온도", "사이즈")]
        self.assertEqual((len(groups), len(options)), (63, 108))
        self.assertEqual(custom.count("\n  ROW("), 63 + 108)
        self.assertTrue(all(r["min_select"] == "0" for r in groups))
        self.assertTrue(all(r["is_default"] == "N" for r in options))

    def test_split_menu_gets_both_temperatures_and_restriction_is_kept(self):
        groups = {(r["source_menu_id"], r["split_temperature"], r["name"]) for r in self.mapping_rows("menu_option_group.csv")}
        for temperature in ("HOT", "ICE"):
            self.assertIn(("SB015", temperature, "샷 추가"), groups)
            self.assertIn(("SB015", temperature, "시럽 추가"), groups)
        self.assertNotIn(("SB015", "HOT", "원두"), groups)
        sb023 = [r["name"] for r in self.mapping_rows("menu_option.csv") if r["source_menu_id"] == "SB023" and r["group_name"] == "원두"]
        self.assertEqual(sb023, ["1/2디카페인"])

    def test_update_recreates_missing_change_identically_and_check_waits_for_register(self):
        committed = self.snapshot()
        os.remove(self.path(CUSTOM_OPTIONS))
        lines = self.read_text("changes/checksums.csv").splitlines(keepends=True)
        self.write_text("changes/checksums.csv", "".join(l for l in lines if not l.startswith("0002-custom-options.sql,")))
        self.assert_fails_without_changes("--check", message="승인한 추가 옵션 변경분이 없다")

        self.assert_succeeds()
        self.assertEqual(self.read_bytes(CUSTOM_OPTIONS), committed["changes/0002-custom-options.sql"])
        self.assert_fails_without_changes("--check", message="체크섬이 기록되지 않은 변경분")
        self.assert_succeeds("--register", self.path(CUSTOM_OPTIONS))
        self.assert_succeeds("--check")
        self.assertEqual(self.snapshot(), committed)

    def test_changed_source_value_of_applied_change_fails(self):
        text = self.read_text("source/Option.csv")
        old = "\nOPT000001,OG00001,샷 추가,600,"
        self.assertIn(old, text)
        self.write_text("source/Option.csv", text.replace(old, "\nOPT000001,OG00001,샷 추가,700,"))
        # PK001은 승인 범위가 아니므로 결과가 같다. 승인 범위인 PK002의 샷 가격을 바꾼다.
        self.assert_succeeds("--check")
        groups = self.source_rows("OptionGroup.csv")
        group = next(g["option_group_id"] for g in groups if g["menu_id"] == "PK002" and g["group_name"] == "샷 추가")
        text = self.read_text("source/Option.csv")
        line = next(l for l in text.splitlines() if l.split(",")[1] == group and l.split(",")[2] == "샷 추가")
        self.write_text("source/Option.csv", text.replace(line, line.replace(",샷 추가,600,", ",샷 추가,700,")))
        self.assert_fails_without_changes("--check", message="다시 만든 changes/0002-custom-options.sql")

    def test_approval_cannot_add_group_missing_from_source(self):
        self.patch_tool(self.APPROVED_MILK, self.APPROVED_MILK.replace('"MG010"', '"MG010", "PK027"'))
        self.assert_fails_without_changes("--check", message="원본 시트에 없는 추가 옵션 그룹")

    def test_approval_cannot_add_option_missing_from_source(self):
        self.patch_tool(self.APPROVED_SB023, self.APPROVED_SB023.replace('["1/2디카페인"]', '["1/2디카페인", "샷 추가"]'))
        self.assert_fails_without_changes("--check", message="원본 그룹에 없는 옵션")

    def test_required_extra_group_is_rejected(self):
        text = self.read_text("source/OptionGroup.csv")
        groups = self.source_rows("OptionGroup.csv")
        group = next(g for g in groups if g["menu_id"] == "PK004" and g["group_name"] == "우유 변경")
        line = next(l for l in text.splitlines() if l.startswith(group["option_group_id"] + ","))
        self.write_text("source/OptionGroup.csv", text.replace(line, line.replace(",우유 변경,0,1,", ",우유 변경,1,1,")))
        self.assert_fails_without_changes("--check", message="선택 그룹(최소 0)만")

