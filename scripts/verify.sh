#!/usr/bin/env bash
# CI와 같은 검사를 로컬에서 실행한다. 없는 부분은 건너뛴다. 마지막에 요약을 출력한다.
cd "$(dirname "$0")/.." || exit 1
results=()
failed=0

# 각 섹션은 서브셸 ( cd dir && ... ) 에서 실행해 cwd가 새지 않게 한다.
step() { # 이름 디렉터리 명령...
  local name="$1" dir="$2"; shift 2
  echo "=== $name ==="
  if (cd "$dir" && "$@"); then results+=("통과  $name"); else results+=("실패  $name"); failed=1; fi
}
skip() { echo "=== $1: 건너뜀 ($2) ==="; results+=("건너뜀 $1 ($2)"); }

if [ -f backend/gradlew ]; then
  step "backend: spotlessCheck test jacoco" backend ./gradlew spotlessCheck test jacocoTestCoverageVerification
else skip backend "backend/gradlew 없음"; fi

if [ -f frontend/package.json ]; then
  if [ -d frontend/node_modules ]; then
    step "frontend: lint" frontend npm run -s lint
    step "frontend: typecheck" frontend npm run -s typecheck
    step "frontend: test" frontend npm test -- --run
    step "frontend: build" frontend npm run -s build
  else skip frontend "node_modules 없음: cd frontend && npm ci"; fi
else skip frontend "frontend/package.json 없음"; fi

if command -v gitleaks >/dev/null 2>&1; then
  step "secrets: gitleaks" . gitleaks detect --no-banner
else skip secrets "gitleaks 미설치"; fi

if [ -f scripts/check_traceability.py ]; then
  # worktree에는 docs/가 없다(로컬 전용). 추적 스크립트가 메인 체크아웃의 PRD를 찾고, enforce 표시도 같은 곳에서 읽는다.
  main_root=$(git rev-parse --path-format=absolute --git-common-dir 2>/dev/null | sed 's#/\.git$##')
  if [ -f docs/.trace-enforce ] || { [ -n "$main_root" ] && [ -f "$main_root/docs/.trace-enforce" ]; }; then
    step "traceability (enforce)" . python3 scripts/check_traceability.py --enforce
  else step "traceability (report)" . python3 scripts/check_traceability.py; fi
fi

echo; echo "===== 요약 ====="
printf '%s\n' "${results[@]}"
if [ "$failed" = 0 ]; then echo "결과: 통과"; else echo "결과: 실패"; fi
exit $failed
