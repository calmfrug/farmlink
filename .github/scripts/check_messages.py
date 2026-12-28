#!/usr/bin/env python3
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent.parent
SCREENS = ROOT / "local-docs" / "SCREENS.md"
JAVA = ROOT / "backend" / "src" / "main" / "java"

STRING = r'"((?:[^"\\]|\\.)*)"'
CONCAT = re.compile(r'{s}((?:\s*\+\s*(?:[A-Z_][A-Z0-9_]*|{s}))*)'.format(s=STRING))
CONSTANT = re.compile(r"static\s+final\s+String\s+(\w+)\s*=\s*([^;]+);", re.S)
INT_CONSTANT = re.compile(r"static\s+final\s+int\s+(\w+)\s*=\s*([\d_]+)\s*;")
ANNOTATION_MESSAGE = re.compile(r"\bmessage\s*=\s*" + STRING)
HANGUL = re.compile(r"[가-힣]")
NUMBER = re.compile(r"\d+(?:,\d{3})*")
GROUPED = re.compile(r"\d{1,3}(?:,\d{3})*")
BEFORE = set(' "|(')
AFTER = set(' "|()')


def join_literal(expr, ints):
    parts = re.findall(r'{s}|([A-Z_][A-Z0-9_]*)'.format(s=STRING), expr)
    out = []
    for literal, name in parts:
        if name:
            if name not in ints:
                return None
            out.append(str(ints[name]))
        else:
            out.append(literal)
    return "".join(out)


def is_message_constant(path, name):
    return path.name.endswith("InputRules.java") or "MESSAGE" in name or name == "REQUIRED"


def messages(root):
    found = []
    for path in sorted(root.rglob("*.java")):
        text = path.read_text(encoding="utf-8")
        ints = {n: int(v.replace("_", "")) for n, v in INT_CONSTANT.findall(text)}
        for name, expr in CONSTANT.findall(text):
            if not is_message_constant(path, name):
                continue
            value = join_literal(expr, ints)
            if value and HANGUL.search(value):
                found.append((path, name, value))
        for value in ANNOTATION_MESSAGE.findall(text):
            if HANGUL.search(value):
                found.append((path, "message", value))
    return found


def validation_section(screens):
    start = screens.find("### 입력 검증 문구")
    if start < 0:
        return ""
    end = screens.find("\n### ", start + 1)
    return screens[start: end if end > 0 else len(screens)]


def pattern(message):
    out, numbers, last = [], [], 0
    for m in NUMBER.finditer(message):
        out.append(re.escape(message[last:m.start()]))
        out.append(r"(?:(\{[A-Z_]+\})|" + re.escape(m.group()) + ")")
        numbers.append(m.group())
        last = m.end()
    out.append(re.escape(message[last:]))
    return re.compile("".join(out)), numbers


def check(message, section):
    regex, numbers = pattern(message)
    for m in regex.finditer(section):
        before = section[m.start() - 1] if m.start() > 0 else " "
        after = section[m.end()] if m.end() < len(section) else " "
        if before not in BEFORE or after not in AFTER:
            continue
        bad = [n for n, g in zip(numbers, m.groups()) if g and not GROUPED.fullmatch(n)]
        if bad:
            return "자리 표시 숫자 " + ", ".join(bad) + "에 천 단위 쉼표가 없다(SCREENS 5절 \"문구의 숫자\")"
        return None
    return "SCREENS 5절 \"입력 검증 문구\" 표에 없는 문구다"


def main(argv):
    screens_path = pathlib.Path(argv[1]) if len(argv) > 1 else SCREENS
    java_root = pathlib.Path(argv[2]) if len(argv) > 2 else JAVA
    if not screens_path.is_file():
        print("check_messages: local-docs/SCREENS.md 없음, 건너뜀")
        return 0
    section = validation_section(screens_path.read_text(encoding="utf-8"))
    problems = []
    for path, name, value in messages(java_root):
        reason = check(value, section)
        if reason:
            rel = path.relative_to(java_root) if path.is_relative_to(java_root) else path
            problems.append(f"{rel} {name}: \"{value}\"\n  {reason}. 표의 문구를 그대로 복사하고 {{자리 표시}}는 PRD 6절 값으로 채운다. 표에 없는 새 문구면 SCREENS 5절 표에 먼저 적는다.")
    for p in problems:
        print(p)
    print(f"check_messages: {len(problems)}건")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
