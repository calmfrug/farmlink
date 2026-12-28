#!/usr/bin/env python3
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent.parent
DOCS = ROOT / "local-docs"
PHASES = ROOT / "phases" / "mvp"
MIGRATIONS = ROOT / "backend" / "src" / "main" / "resources" / "db" / "migration"

REQ = re.compile(r"\b(MEM|GRD|JOB|APP|PAY|REV|RPT|ADM|BAT|NOT|SEK|PRV|WTH)-\d{2}\b")
ERULE = re.compile(r"\bE-\d{2}\b")
ADR = re.compile(r"\bADR-\d{3}\b")
CODE = re.compile(r"\b[A-Z][A-Z_]{4,}\b")
PATH = re.compile(r"(GET|POST|PUT|PATCH|DELETE)(?:·(?:GET|POST|PUT|PATCH|DELETE))*\s+(/api/[A-Za-z0-9_/{}\-.\[\]*]+)")

findings = []


def find(msg):
    findings.append(msg)


def read(p):
    return p.read_text(encoding="utf-8")


def section(text, start, end=None):
    i = text.find(start)
    if i < 0:
        return ""
    j = text.find(end, i + len(start)) if end else -1
    return text[i: j if j > 0 else len(text)]


def table_rows(text):
    for line in text.splitlines():
        if line.startswith("|") and not line.startswith("|---"):
            yield [c.strip() for c in line.strip().strip("|").split("|")]


def norm_path(p):
    p = p.rstrip(".,)")
    p = re.sub(r"\{[^}]+\}", "{}", p)
    p = re.sub(r"\?.*$", "", p)
    return p


def main():
    if not DOCS.is_dir():
        print("check_docs: local-docs/ 없음, 건너뜀")
        return 0
    prd = read(DOCS / "PRD.md")
    api = read(DOCS / "API.md")
    screens = read(DOCS / "SCREENS.md")
    adr = read(DOCS / "ADR.md")
    all_docs = {p.name: read(p) for p in DOCS.glob("*.md")}
    steps = {p.name: read(p) for p in sorted(PHASES.glob("step*.md"))} if PHASES.is_dir() else {}

    s3 = section(prd, "## 3.", "## 4.")
    s8 = section(prd, "## 8.", "## 9.")
    req3, p1 = {}, set()
    for row in table_rows(s3):
        if row and REQ.fullmatch(row[0]):
            req3[row[0]] = row[-1]
            if row[-1] == "P1":
                p1.add(row[0])
    req8 = {row[0] for row in table_rows(s8) if row and REQ.fullmatch(row[0])}
    for i in sorted(set(req3) - req8):
        find(f"[추적 불가] PRD 8절에 {i} 인수 조건이 없다")
    for i in sorted(req8 - set(req3)):
        find(f"[추적 불가] PRD 8절의 {i}가 3절 요구사항에 없다")

    s5 = section(prd, "## 5.", "## 6.")
    edef = {row[0] for row in table_rows(s5) if row and ERULE.fullmatch(row[0])}
    used = {}
    for name, text in {**all_docs, **steps}.items():
        for e in set(ERULE.findall(text)):
            used.setdefault(e, set()).add(name)
    for e in sorted(set(used) - edef):
        find(f"[추적 불가] {e}를 참조하지만 PRD 5절에 없다: {', '.join(sorted(used[e]))}")
    prd_wo_s5 = prd.replace(s5, "")
    for e in sorted(edef):
        refs = used.get(e, set()) - {"PRD.md"}
        if e not in ERULE.findall(prd_wo_s5) and not refs:
            find(f"[추적 불가] {e}를 참조하는 요구사항·문서가 없다")

    errtab = section(api, "### 오류 코드", "## ")
    codes = {}
    for row in table_rows(errtab):
        if len(row) >= 2 and row[0].isdigit():
            codes[row[1]] = row[0]
    known_words = set(codes) | {
        "USER", "ADMIN", "ACTIVE", "SUSPENDED", "WITHDRAWN", "PENDING", "OPEN", "CLOSED", "COMPLETED",
        "CANCELED", "REJECTED", "APPLIED", "ACCEPTED", "NO_SHOW", "ATTENDED", "UNPAID", "PAID", "RECEIVED",
        "DISMISSED", "SPROUT", "NORMAL", "GOOD", "BEST", "SYSTEM", "POSTER", "WORKER", "AUTO", "MANUAL",
    }
    for row in table_rows(section(screens, "## 3.", "## 4.")):
        if len(row) >= 2 and (row[0].isdigit()) and CODE.fullmatch(row[1]):
            if row[1] not in codes:
                find(f"[모순] SCREENS 3절 오류 코드 {row[1]}가 API 오류 코드 표에 없다")
            elif codes[row[1]] != row[0]:
                find(f"[모순] {row[1]}의 HTTP 상태: API {codes[row[1]]}, SCREENS {row[0]}")
    for code in codes:
        if code not in screens:
            find(f"[누락] API 오류 코드 {code}의 화면 처리가 SCREENS 3절에 없다")
    err_ctx = re.compile(r"\b(4\d\d|5\d\d)\s+([A-Z][A-Z_]{4,})\b")
    for name, text in {**all_docs, **steps}.items():
        for status, code in set(err_ctx.findall(text)):
            if code in codes and codes[code] != status:
                find(f"[모순] {name}: {status} {code}, API 표는 {codes[code]}")
            if code not in codes and code not in known_words and code.endswith(("_INVALID", "_FULL", "_BLOCKED", "_CLOSED", "_ROWS", "_LOCKED", "_FOUND", "_STATE", "_LARGE", "_INPUT")):
                find(f"[추적 불가] {name}: 오류 코드 {code}가 API 오류 코드 표에 없다")

    api_paths = {norm_path(p) for _, p in PATH.findall(api)}
    for row in table_rows(api):
        if len(row) > 2 and row[0] in {"GET", "POST", "PUT", "PATCH", "DELETE", "GET·PATCH"} and row[1].startswith("/api/"):
            api_paths.add(norm_path(row[1]))
    for _, p in PATH.findall(screens):
        n = norm_path(p)
        if "..." in p or "[" in p or "**" in p:
            continue
        if n not in api_paths and not any(
            re.fullmatch(re.escape(a).replace(r"\{\}", "[^/]+"), n) for a in api_paths
        ):
            find(f"[추적 불가] SCREENS가 부르는 {p}가 API에 없다")

    adr_def = set(re.findall(r"^## (ADR-\d{3})", adr, re.M))
    for name, text in {**all_docs, **steps}.items():
        for a in sorted(set(ADR.findall(text)) - adr_def):
            find(f"[추적 불가] {name}: {a}가 ADR.md에 없다")

    if steps:
        step_nums, covered = set(), set()
        deps = {}
        for name, text in steps.items():
            fm = text.split("---")[1] if text.startswith("---") else ""
            m = re.search(r"^step:\s*(\d+)", fm, re.M)
            if not m:
                find(f"[누락] {name}: frontmatter step 번호가 없다")
                continue
            n = int(m.group(1))
            step_nums.add(n)
            rq = re.search(r"^requirements:\s*\[(.*)\]", fm, re.M)
            for r in (rq.group(1).split(",") if rq else []):
                r = r.strip()
                if REQ.fullmatch(r):
                    covered.add(r)
                    if r not in req3:
                        find(f"[추적 불가] {name}: 요구사항 {r}가 PRD에 없다")
            dp = re.search(r"^depends_on:\s*\[(.*)\]", fm, re.M)
            deps[name] = [int(x) for x in re.findall(r"\d+", dp.group(1))] if dp else []
        for name, ds in deps.items():
            for d in ds:
                if d not in step_nums:
                    find(f"[추적 불가] {name}: depends_on {d} step이 없다")
        for r in sorted(p1 - covered):
            find(f"[추적 불가] P1 요구사항 {r}를 맡은 step이 없다")

    erd = read(DOCS / "ERD.md")
    plan = {}
    for row in table_rows(section(erd, "## 마이그레이션 계획", "## ")):
        m = re.fullmatch(r"V(\d+)", row[0]) if row else None
        if m and len(row) >= 2:
            plan[int(m.group(1))] = row[1].strip("`")
    for n, name in plan.items():
        if not name.startswith(f"V{n}__"):
            find(f"[모순] ERD 마이그레이션 계획 V{n}의 파일 이름이 {name}이다")
    for f in sorted(MIGRATIONS.glob("V*__*.sql")):
        n = int(re.match(r"V(\d+)__", f.name).group(1))
        if plan.get(n) != f.name:
            find(f"[모순] 마이그레이션 {f.name}이 ERD 마이그레이션 계획(V{n}: {plan.get(n)})과 다르다")
    for name, text in steps.items():
        for m in set(re.finditer(r"\b(V(\d+)__\w+\.sql)", text)):
            if plan.get(int(m.group(2))) != m.group(1):
                find(f"[모순] {name}의 {m.group(1)}가 ERD 마이그레이션 계획(V{m.group(2)}: {plan.get(int(m.group(2)))})과 다르다")

    for f in findings:
        print(f)
    print(f"check_docs: {len(findings)}건")
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
