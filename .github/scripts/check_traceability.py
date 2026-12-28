#!/usr/bin/env python3
"""요구사항 추적 검사.

ID 출처(우선순위): --prd PATH, local-docs/PRD.md, 메인 worktree의 local-docs/PRD.md,
추적 파일 .github/requirement-ids.txt (local-docs/는 git-ignored라 CI는 이 파일을 쓴다).
넷 다 없으면 건너뛰고 exit 0이다.
PRD의 요구사항 표(`| MEM-01 | ... | P1 |`)에서 P1/P2 ID를 읽고,
테스트 파일에서 `[ID]` 표기를 찾아 커버 여부를 표로 출력한다.
  - backend/src/test/**/*.java
  - frontend/src/**/*.test.ts(x)
  - frontend/e2e/**/*.spec.ts
옵션:
  --enforce          P1 중 테스트 없는 ID가 있으면 exit 1. 기본은 보고만 한다.
                     .github/trace-enforce 파일이 있으면(추적 대상) --enforce 없이도 enforce 모드다.
                     (하위 호환: local-docs/.trace-enforce도 인정한다)
  --ids ID1,ID2      그 ID만 검사. 하나라도 `[ID]` 테스트가 없거나 목록에 없는 ID면 exit 1.
  --paths p1,p2      테스트 스캔을 이 경로(프로젝트 루트 기준)로 제한한다. 예: --ids X --paths frontend/src
  --prd PATH         PRD 경로를 직접 지정
  --export-ids PATH  PRD에서 ID 목록(`ID<TAB>P1|P2`)을 만들어 PATH에 쓴다. 보통 .github/requirement-ids.txt
  --check-export     .github/requirement-ids.txt가 PRD와 다르면 exit 1 (PRD 없으면 건너뜀)
.github/trace-pending(한 줄에 ID 하나, #은 주석)의 ID는 아직 구현하지 않은 P1이라 enforce에서 빼고(ADR-051),
그 ID에 [ID] 테스트가 생기면 목록에서 지우라고 exit 1이다. --ids 검사는 목록과 무관하다.
추적 대상은 요구사항 표의 AAA-NN 형식 ID(P1/P2)뿐이다. E-xx 규칙은 추적하지 않는다.
"""
import argparse
import fnmatch
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
ROW_RE = re.compile(r"^\|\s*([A-Z]{2,5}-\d{2,3})\s*\|.*\|\s*(P[12])\s*\|\s*$")


IDS_FILE = ROOT / ".github" / "requirement-ids.txt"
PENDING_FILE = ROOT / ".github" / "trace-pending"
HEADER = "# local-docs/PRD.md에서 생성. 직접 고치지 말 것"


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
    if explicit:
        p = Path(explicit)
        return p if p.is_file() else None
    local = ROOT / "local-docs" / "PRD.md"
    if local.is_file():
        return local
    mr = main_root()
    if mr and (mr / "local-docs" / "PRD.md").is_file():
        return mr / "local-docs" / "PRD.md"
    return None


def enforce_marker():
    cands = [ROOT / ".github" / "trace-enforce", ROOT / "local-docs" / ".trace-enforce"]
    mr = main_root()
    if mr:
        cands.append(mr / "local-docs" / ".trace-enforce")
    return any(c.is_file() for c in cands)


def parse_requirements(prd):
    reqs = {}
    for line in prd.read_text(encoding="utf-8").splitlines():
        m = ROW_RE.match(line.strip())
        if m:
            reqs[m.group(1)] = m.group(2)
    return reqs


def parse_pending(path=None):
    path = path or PENDING_FILE
    if not path.is_file():
        return set()
    ids = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.split("#", 1)[0].strip()
        if line:
            ids.add(line)
    return ids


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
    ("frontend/e2e", "*.spec.ts"),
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


def covered_at(ref, reqs, paths=None):
    names = subprocess.run(["git", "ls-tree", "-r", "--name-only", ref], cwd=ROOT,
                           capture_output=True, text=True, check=True).stdout.splitlines()
    wanted = {str(f.relative_to(ROOT)) for f in test_files(paths)} | {
        n for n in names
        for base, pat in DEFAULT_LOCATIONS
        if n.startswith(base + "/") and fnmatch.fnmatch(n.rsplit("/", 1)[-1], pat)
        and "node_modules" not in n}
    covered = set()
    for n in sorted(wanted & set(names)):
        text = subprocess.run(["git", "show", f"{ref}:{n}"], cwd=ROOT,
                              capture_output=True, text=True).stdout
        covered |= {rid for rid in reqs if f"[{rid}]" in text}
    return covered


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--enforce", action="store_true", help="P1 ID에 테스트가 없으면 exit 1")
    ap.add_argument("--prd", help="PRD.md 경로 (기본: local-docs/PRD.md, 없으면 메인 worktree의 local-docs/PRD.md)")
    ap.add_argument("--paths", help="쉼표로 구분한 테스트 스캔 경로 (기본: 모든 테스트 위치)")
    ap.add_argument("--export-ids", metavar="PATH", help="PRD에서 ID 목록을 만들어 PATH에 쓴다")
    ap.add_argument("--check-export", action="store_true", help=".github/requirement-ids.txt가 PRD와 다르면 exit 1")
    ap.add_argument("--base", metavar="REF", help="REF에서 테스트가 있던 ID가 지금 없으면 report-only여도 exit 1")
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
                  "python3 .github/scripts/check_traceability.py --export-ids .github/requirement-ids.txt")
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

    files_by_id = {}
    paths = [x.strip() for x in args.paths.split(",") if x.strip()] if args.paths else None
    for f in test_files(paths):
        text = f.read_text(encoding="utf-8", errors="ignore")
        for rid in reqs:
            if f"[{rid}]" in text:
                files_by_id.setdefault(rid, set()).add(str(f.relative_to(ROOT)))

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
                ok = i in files_by_id
                print(f"{i:<8} {'있음' if ok else '없음'}")
                if not ok:
                    lacking.append(i)
        if lacking:
            print("테스트 없는 ID: " + ", ".join(lacking))
        return 1 if (bad or lacking) else 0

    print(f"{'ID':<8} {'우선':<4} {'상태':<6} 테스트 파일 수")
    for rid, pri in reqs.items():
        n = len(files_by_id.get(rid, ()))
        print(f"{rid:<8} {pri:<4} {'있음' if n else '없음':<6} {n}")

    lost = sorted(set(covered_at(args.base, reqs, paths)) - set(files_by_id)) if args.base else []
    pending = parse_pending()
    stale = sorted(i for i in pending if i not in reqs or reqs[i] != "P1")
    done = sorted(i for i in pending if i in files_by_id)
    p1 = [r for r, p in reqs.items() if p == "P1"]
    missing = [r for r in p1 if r not in files_by_id and r not in pending]
    waiting = [r for r in p1 if r not in files_by_id and r in pending]
    print(f"\nP1 {len(p1) - len(missing)}/{len(p1)} 커버, P2 "
          f"{sum(1 for r, p in reqs.items() if p == 'P2' and r in files_by_id)}/"
          f"{sum(1 for p in reqs.values() if p == 'P2')} 커버")
    if lost:
        print(f"{args.base}에서는 테스트가 있었는데 지금 없는 ID: " + ", ".join(lost))
        print("[ID] 표기를 지우거나 바꾼 테스트를 되돌리거나, 요구사항이 빠졌으면 PRD를 먼저 고친다.")
    if waiting:
        print("구현 전이라 강제에서 뺀 P1(.github/trace-pending): " + ", ".join(waiting))
    if done:
        print("테스트가 생긴 ID가 .github/trace-pending에 남아 있다. 그 줄을 지운다: " + ", ".join(done))
    if stale:
        print(".github/trace-pending에 PRD의 P1이 아닌 ID가 있다. 그 줄을 지운다: " + ", ".join(stale))
    if missing:
        print("테스트 없는 P1: " + ", ".join(missing))
        if enforce:
            return 1
        print("(report-only 모드: 실패 처리하지 않음)")
    return 1 if (lost or done or stale) else 0


if __name__ == "__main__":
    sys.exit(main())
