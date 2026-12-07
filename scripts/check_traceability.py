#!/usr/bin/env python3
"""요구사항 추적 검사.

docs/PRD.md의 요구사항 표(`| MEM-01 | ... | P1 |`)에서 P1/P2 ID를 읽고,
테스트 파일에서 `[ID]` 표기를 찾아 커버 여부를 표로 출력한다.
  - backend/src/test/**/*.java
  - frontend/src/**/*.test.ts(x)
  - e2e/**/*.spec.ts
--enforce를 주면 P1 중 테스트가 없는 ID가 있을 때 exit 1. 기본은 보고만 한다.
--ids ID1,ID2,...를 주면 그 ID만 검사한다. 하나라도 `[ID]` 테스트가 없으면 exit 1,
PRD에 없는 ID가 있어도 exit 1이다.
추적 대상은 요구사항 표의 AAA-NN 형식 ID(P1/P2)뿐이다. E-xx 규칙은 추적하지 않는다.
"""
import argparse
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ROW_RE = re.compile(r"^\|\s*([A-Z]{2,5}-\d{2,3})\s*\|.*\|\s*(P[12])\s*\|\s*$")


def find_prd(explicit):
    """PRD 위치: --prd, 현재 루트의 docs/PRD.md, 메인 worktree 루트의 docs/PRD.md 순서."""
    if explicit:
        p = Path(explicit)
        return p if p.is_file() else None
    local = ROOT / "docs" / "PRD.md"
    if local.is_file():
        return local
    try:
        out = subprocess.run(["git", "rev-parse", "--path-format=absolute", "--git-common-dir"],
                             capture_output=True, text=True, timeout=10, cwd=ROOT)
        if out.returncode == 0 and out.stdout.strip():
            cand = Path(out.stdout.strip()).parent / "docs" / "PRD.md"
            if cand.is_file():
                return cand
    except Exception:
        pass
    return None


def parse_requirements(prd):
    reqs = {}
    for line in prd.read_text(encoding="utf-8").splitlines():
        m = ROW_RE.match(line.strip())
        if m:
            reqs[m.group(1)] = m.group(2)
    return reqs


def test_files():
    patterns = [
        ("backend/src/test", "*.java"),
        ("frontend/src", "*.test.ts"),
        ("frontend/src", "*.test.tsx"),
        ("e2e", "*.spec.ts"),
    ]
    for base, pat in patterns:
        d = ROOT / base
        if d.is_dir():
            for p in d.rglob(pat):
                if "node_modules" not in p.parts:
                    yield p


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--enforce", action="store_true", help="P1 ID에 테스트가 없으면 exit 1")
    ap.add_argument("--prd", help="PRD.md 경로 (기본: docs/PRD.md, 없으면 메인 worktree의 docs/PRD.md)")
    ap.add_argument("--ids", help="쉼표로 구분한 ID만 검사 (AAA-NN 형식, E-xx 규칙은 추적 대상 아님)")
    args = ap.parse_args()

    prd = find_prd(args.prd)
    if prd is None:
        # PRD는 로컬 전용이라 CI에는 없다. --enforce여도 건너뛴다.
        print("PRD 없음: 요구사항 추적 검사를 건너뜀")
        return 0
    reqs = parse_requirements(prd)
    if not reqs:
        print("PRD에서 요구사항 ID를 찾지 못했다.")
        return 1 if args.enforce else 0

    found = {}  # ID -> 파일 목록
    for f in test_files():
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
        if args.enforce:
            return 1
        print("(report-only 모드: 실패 처리하지 않음)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
