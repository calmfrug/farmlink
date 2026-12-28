#!/usr/bin/env bash
cd "$(dirname "$0")/../.." || exit 1
results=()
failed=0
skipped=0

step() {
  local name="$1" dir="$2"; shift 2
  echo "=== $name ==="
  if (cd "$dir" && "$@"); then results+=("통과  $name"); else results+=("실패  $name"); failed=1; fi
}
skip() { echo "=== $1: 건너뜀 ($2) ==="; results+=("건너뜀 $1 ($2)"); skipped=1; }

frontend_only=0
changed=""
if git rev-parse --verify -q origin/main >/dev/null; then
  changed=$( { git diff --name-only --no-renames origin/main...HEAD; git diff --name-only --no-renames HEAD; git ls-files --others --exclude-standard; } | sort -u)
fi
if [ -n "$changed" ] && ! grep -qvE '^frontend/' <<<"$changed" && ! grep -qx 'frontend/src/api/openapi.json' <<<"$changed"; then
  frontend_only=1
fi

if [ "$frontend_only" = 1 ]; then
  results+=("해당 없음 backend (frontend만 바뀜: backend는 origin/main과 같아 CI도 돌리지 않는다)")
elif [ -f backend/gradlew ]; then
  step "backend: spotlessCheck test jacoco" backend ./gradlew spotlessCheck test jacocoTestCoverageVerification
  # OpenApiExportTest가 테스트 중에 openapi.json을 다시 쓴다. CI와 같은 비교로, 다시 만든 결과가 커밋(스테이징)되지 않았으면 실패한다.
  if git ls-files --error-unmatch frontend/src/api/openapi.json >/dev/null 2>&1; then
    step "api: openapi.json 커밋됨(git add 필요 여부)" . git diff --exit-code --stat -- frontend/src/api/openapi.json
  fi
else skip backend "backend/gradlew 없음"; fi

if [ -f frontend/package.json ]; then
  if [ -d frontend/node_modules ]; then
    if (cd frontend && node -e 'process.exit(require("./package.json").scripts?.["gen:api"] ? 0 : 1)'); then
      step "frontend: src/api가 openapi.json과 맞음(gen:api 뒤 git add 필요 여부)" frontend sh -c 'npm run -s gen:api && git diff --exit-code --stat -- src/api'
    fi
    step "frontend: lint" frontend npm run -s lint
    step "frontend: typecheck" frontend npm run -s typecheck
    step "frontend: test" frontend npm test -- --run
    step "frontend: build" frontend npm run -s build
  else skip frontend "node_modules 없음: cd frontend && npm ci"; fi
else skip frontend "frontend/package.json 없음"; fi

if command -v gitleaks >/dev/null 2>&1; then
  step "secrets: gitleaks" . gitleaks detect --no-banner
else skip secrets "gitleaks 미설치"; fi

if git rev-parse --verify -q origin/main >/dev/null; then
  step "ratchet: 새 주석·검사 억제·번역투" . python3 .github/scripts/check_ratchet.py --base origin/main
else skip ratchet "origin/main 없음: git fetch origin main"; fi

if [ -f .github/scripts/check_traceability.py ]; then
  step "traceability: requirement-ids 동기화" . python3 .github/scripts/check_traceability.py --check-export
  if git rev-parse --verify -q origin/main >/dev/null; then
    step "traceability" . python3 .github/scripts/check_traceability.py --base origin/main
  else
    step "traceability" . python3 .github/scripts/check_traceability.py
  fi
fi

if [ -d local-docs ] && [ -f .github/scripts/check_docs.py ]; then
  step "docs: 설계 문서 기계 검사" . python3 .github/scripts/check_docs.py
  step "docs: 서버 검증 문구와 SCREENS 5절 대조" . python3 .github/scripts/check_messages.py
else results+=("해당 없음 docs (local-docs/ 없음: 로컬 전용 문서라 CI도 돌리지 않는다)"); fi

echo; echo "===== 요약 ====="
printf '%s\n' "${results[@]}"
if [ "$failed" != 0 ]; then echo "결과: 실패"; exit 1; fi
if [ "$skipped" != 0 ]; then
  echo "결과: 불완전 (건너뛴 검사가 있어 CI와 같은 검사가 아니다. 위 안내대로 준비한 뒤 다시 돌린다)"
  exit 3
fi
echo "결과: 통과"
