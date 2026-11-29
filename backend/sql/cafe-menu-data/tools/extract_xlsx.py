"""카페·메뉴 원본 Excel(.xlsx)의 모든 시트를 CSV로 추출한다.

표준 라이브러리만 쓴다. 원본 Excel은 읽기만 하고 수정하지 않는다.
결과 CSV(source/)가 변환 도구(generate.py)의 입력이며 저장소에서 버전 관리한다.

사용법 (backend/sql/cafe-menu-data에서):
    python tools/extract_xlsx.py <원본.xlsx> source

- 시트마다 <시트 이름>.csv를 UTF-8(BOM 없음), LF 줄바꿈으로 쓴다.
- 빈 셀은 빈 문자열, 정수 값은 소수점 없이 쓴다.
- source/SOURCE.txt에 원본 파일 이름, 크기, SHA-256과 시트 목록을 기록한다.
"""

import csv
import hashlib
import os
import re
import sys
import zipfile
import xml.etree.ElementTree as ET

NS = {
    "m": "http://schemas.openxmlformats.org/spreadsheetml/2006/main",
    "r": "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
    "pr": "http://schemas.openxmlformats.org/package/2006/relationships",
}


def text_of(element):
    """<si> 또는 <is> 안의 모든 <t> 텍스트를 이어 붙인다(서식이 나뉜 문자열 포함). 발음 표기(rPh)는 뺀다."""
    nodes = element.findall("m:t", NS) + element.findall("m:r/m:t", NS)
    return "".join(node.text or "" for node in nodes)


def column_index(ref):
    letters = re.match(r"[A-Z]+", ref).group(0)
    index = 0
    for ch in letters:
        index = index * 26 + (ord(ch) - ord("A") + 1)
    return index - 1


def number_text(raw):
    value = float(raw)
    if value.is_integer() and abs(value) < 2**53:
        return str(int(value))
    return raw


def read_sheet(archive, path, shared):
    root = ET.fromstring(archive.read(path))
    rows = []
    for row in root.iter(f"{{{NS['m']}}}row"):
        values = {}
        for cell in row.findall("m:c", NS):
            kind = cell.get("t", "n")
            raw = cell.find("m:v", NS)
            if kind == "s":
                value = shared[int(raw.text)]
            elif kind == "inlineStr":
                value = text_of(cell.find("m:is", NS))
            elif raw is None or raw.text is None:
                value = ""
            elif kind in ("str", "e"):
                value = raw.text
            elif kind == "b":
                value = "TRUE" if raw.text == "1" else "FALSE"
            else:
                value = number_text(raw.text)
            values[column_index(cell.get("r"))] = value
        width = max(values) + 1 if values else 0
        rows.append([values.get(i, "") for i in range(width)])
    # 시트 전체의 열 수에 맞춘다(뒤쪽 빈 셀 포함).
    width = max((len(r) for r in rows), default=0)
    rows = [r + [""] * (width - len(r)) for r in rows]
    while rows and not any(rows[-1]):
        rows.pop()
    return rows


def main():
    if len(sys.argv) != 3:
        sys.exit("사용법: python tools/extract_xlsx.py <원본.xlsx> <출력 폴더>")
    xlsx, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    with open(xlsx, "rb") as f:
        content = f.read()
    with zipfile.ZipFile(xlsx) as archive:
        shared = []
        if "xl/sharedStrings.xml" in archive.namelist():
            root = ET.fromstring(archive.read("xl/sharedStrings.xml"))
            shared = [text_of(si) for si in root.findall("m:si", NS)]
        workbook = ET.fromstring(archive.read("xl/workbook.xml"))
        rels = ET.fromstring(archive.read("xl/_rels/workbook.xml.rels"))
        targets = {rel.get("Id"): rel.get("Target") for rel in rels.findall("pr:Relationship", NS)}
        sheets = []
        for sheet in workbook.find("m:sheets", NS).findall("m:sheet", NS):
            name = sheet.get("name")
            target = targets[sheet.get(f"{{{NS['r']}}}id")].lstrip("/")
            path = target if target.startswith("xl/") else "xl/" + target
            rows = read_sheet(archive, path, shared)
            with open(os.path.join(out, f"{name}.csv"), "w", newline="", encoding="utf-8") as f:
                csv.writer(f, lineterminator="\n").writerows(rows)
            sheets.append((name, len(rows)))
    with open(os.path.join(out, "SOURCE.txt"), "w", newline="\n", encoding="utf-8") as f:
        f.write(f"file: {os.path.basename(xlsx)}\n")
        f.write(f"bytes: {len(content)}\n")
        f.write(f"sha256: {hashlib.sha256(content).hexdigest()}\n")
        f.write("sheets (name, rows including header):\n")
        for name, count in sheets:
            f.write(f"  {name}: {count}\n")
    for name, count in sheets:
        print(f"{name}: {count}")


if __name__ == "__main__":
    main()
