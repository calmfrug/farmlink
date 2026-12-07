#!/usr/bin/env python3
"""요구사항 추적 검사.

ID 출처(우선순위): --prd PATH, docs/PRD.md, 메인 worktree의 docs/PRD.md,
추적 파일 .github/requirement-ids.txt (docs/는 git-ignored라 CI는 이 파일을 쓴다).
넷 다 없으면 건너뛰고 exit 0이다.
PRD의 요구사항 표(`| MEM-01 | ... | P1 |`)에서 P1/P2 ID를 읽고,
테스트 파일에서 `[ID]` 표기를 찾아 커버 여부를 표로 출력한다.
  - backend/src/test/**/*.java
  - frontend/src/**/*.test.ts(x)
  - e2e/**/*.spec.ts
옵션:
  --enforce          P1 중 테스트 없는 ID가 있으면 exit 1. 기본은 보고만 한다.
                     .github/trace-enforce 파일이 있으면(추적 대상) --enforce 없이도 enforce 모드다.
                     (하위 호환: docs/.trace-enforce도 인정한다)
  --ids ID1,ID2      그 ID만 검사. 하나라도 `[ID]` 테스트가 없거나 목록에 없는 ID면 exit 1.
  --paths p1,p2      테스트 스캔을 이 경로(프로젝트 루트 기준)로 제한한다. 예: --ids X --paths frontend/src
  --prd PATH         PRD 경로를 직접 지정
  --export-ids PATH  PRD에서 ID 목록(`ID<TAB>P1|P2`)을 만들어 PATH에 쓴다. 보통 .github/requirement-ids.txt
  --check-export     .github/requirement-ids.txt가 PRD와 다르면 exit 1 (PRD 없으면 건너뜀)
추적 대상은 요구사항 표의 AAA-NN 형식 ID(P1/P2)뿐이다. E-xx 규칙은 추적하지 않는다.
"""
import argparse
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ROW_RE = re.compile(r"^\|\s*([A-Z]{2,5}-\d{2,3})\s*\|.*\|\s*(P[12])\s*\|\s*$")


IDS_FILE = ROOT / ".github" / "requirement-ids.txt"
HEADER = "# docs/PRD.md에서 생성. 직접 고치지 말 것"


def main_root():
    try:
        out = subprocess.run(["git", "rev-parse", "--path-format=absolute", "--git-common-dir"],
                             capture_output=True, text=True, timeout=10, cwd=ROOT)
        if out.returncode == 0 and out.stdout.strip():
            return Path(out.stdout.strip()).parent
    except Exception:
        pass
    return None


def find_prd(explicit):
    """PRD 위치: --prd, 현재 루트의 docs/PRD.md, 메인 worktree 루트의 docs/PRD.md 순서."""
    if explicit:
        p = Path(explicit)
        return p if p.is_file() else None
    local = ROOT / "docs" / "PRD.md"
    if local.is_file():
        return local
    mr = main_root()
    if mr and (mr / "docs" / "PRD.md").is_file():
        return mr / "docs" / "PRD.md"
    return None


def enforce_marker():
    cands = [ROOT / ".github" / "trace-enforce", ROOT / "docs" / ".trace-enforce"]
    mr = main_root()
    if mr:
        cands.append(mr / "docs" / ".trace-enforce")
    return any(c.is_file() for c in cands)


def parse_requirements(prd):
    reqs = {}
    for line in prd.read_text(encoding="utf-8").splitlines():
        m = ROW_RE.match(line.strip())
        if m:
            reqs[m.group(1)] = m.group(2)
    return reqs


def parse_ids_file(path):
    reqs = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split()
        if len(parts) == 2 and parts[1] in ("P1", "P2"):
            reqs[parts[0]] = parts[1]
    return reqs


def render_ids(reqs):
    return HEADER + "\n" + "".join(f"{i}\t{reqs[i]}\n" for i in sorted(reqs))


TEST_PATTERNS = ["*.java", "*.test.ts", "*.test.tsx", "*.spec.ts"]
DEFAULT_LOCATIONS = [
    ("backend/src/test", "*.java"),
    ("frontend/src", "*.test.ts"),
    ("frontend/src", "*.test.tsx"),
    ("e2e", "*.spec.ts"),
]


def test_files(paths=None):
    if paths:
        patterns = [(p, pat) for p in paths for pat in TEST_PATTERNS]
    else:
        patterns = DEFAULT_LOCATIONS
    seen = set()
    for base, pat in patterns:
        d = ROOT / base
        if d.is_dir():
            for p in d.rglob(pat):
                if "node_modules" not in p.parts and p not in seen:
                    seen.add(p)
                    yield p


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--enforce", action="store_true", help="P1 ID에 테스트가 없으면 exit 1")
    ap.add_argument("--prd", help="PRD.md 경로 (기본: docs/PRD.md, 없으면 메인 worktree의 docs/PRD.md)")
    ap.add_argument("--paths", help="쉼표로 구분한 테스트 스캔 경로 (기본: 모든 테스트 위치)")
    ap.add_argument("--export-ids", metavar="PATH", help="PRD에서 ID 목록을 만들어 PATH에 쓴다")
    ap.add_argument("--check-export", action="store_true", help=".github/requirement-ids.txt가 PRD와 다르면 exit 1")
    ap.add_argument("--ids", help="쉼표로 구분한 ID만 검사 (AAA-NN 형식, E-xx 규칙은 추적 대상 아님)")
    args = ap.parse_args()

    prd = find_prd(args.prd)

    if args.export_ids:
        if prd is None:
            print("PRD 없음: 내보낼 수 없다")
            return 1
        reqs = parse_requirements(prd)
        if not reqs:
            print("PRD에서 요구사항 ID를 찾지 못했다.")
            return 1
        out = Path(args.export_ids)
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(render_ids(reqs), encoding="utf-8")
        print(f"{out}: {len(reqs)}개 ID 기록")
        return 0

    if args.check_export:
        if prd is None:
            print("PRD 없음: export 동기화 검사를 건너뜀")
            return 0
        want = render_ids(parse_requirements(prd))
        have = IDS_FILE.read_text(encoding="utf-8") if IDS_FILE.is_file() else None
        if have != want:
            print(".github/requirement-ids.txt가 PRD와 다르다. 실행: "
                  "python3 scripts/check_traceability.py --export-ids .github/requirement-ids.txt")
            return 1
        print("requirement-ids.txt가 PRD와 같다")
        return 0

    if prd is not None:
        reqs = parse_requirements(prd)
    elif IDS_FILE.is_file():
        reqs = parse_ids_file(IDS_FILE)
        print("ID 출처: .github/requirement-ids.txt")
    else:
        print("PRD와 requirement-ids.txt 없음: 요구사항 추적 검사를 건너뜀")
        return 0
    enforce = args.enforce or enforce_marker()
    if not reqs:
        print("요구사항 ID를 찾지 못했다.")
        return 1 if enforce else 0

    found = {}  # ID -> 파일 목록
    paths = [x.strip() for x in args.paths.split(",") if x.strip()] if args.paths else None
    for f in test_files(paths):
        text = f.read_text(encoding="utf-8", errors="ignore")
        for rid in reqs:
            if f"[{rid}]" in text:
                found.setdefault(rid, set()).add(str(f.relative_to(ROOT)))

    if args.ids is not None:
        ids = [i.strip() for i in args.ids.split(",") if i.strip()]
        if not ids:
            print("--ids에 ID가 없다.")
            return 1
        bad = [i for i in ids if i not in reqs]
        for i in bad:
            print(f"{i:<8} PRD에 없는 ID")
        lacking = []
        for i in ids:
            if i in reqs:
                ok = i in found
                print(f"{i:<8} {'있음' if ok else '없음'}")
                if not ok:
                    lacking.append(i)
        if lacking:
            print("테스트 없는 ID: " + ", ".join(lacking))
        return 1 if (bad or lacking) else 0

    print(f"{'ID':<8} {'우선':<4} {'상태':<6} 테스트 파일 수")
    for rid, pri in reqs.items():
        n = len(found.get(rid, ()))
        print(f"{rid:<8} {pri:<4} {'있음' if n else '없음':<6} {n}")

    p1 = [r for r, p in reqs.items() if p == "P1"]
    missing = [r for r in p1 if r not in found]
    print(f"\nP1 {len(p1) - len(missing)}/{len(p1)} 커버, P2 "
          f"{sum(1 for r, p in reqs.items() if p == 'P2' and r in found)}/"
          f"{sum(1 for p in reqs.values() if p == 'P2')} 커버")
    if missing:
        print("테스트 없는 P1: " + ", ".join(missing))
        if enforce:
            return 1
        print("(report-only 모드: 실패 처리하지 않음)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
