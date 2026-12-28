#!/usr/bin/env bash
# PR이 바꾼 파일을 보고 그 검사가 필요한지 정한다. PR이 아니면(main push) 항상 run=true다.
# 사용: BASE_REF=<대상 브랜치> .github/scripts/ci_needed.sh '<무관한 파일 패턴>' ['<무관한 패턴에 맞아도 검사할 패턴>']
# 출력: run=true 또는 run=false. 조회가 실패하면 실패로 끝난다.
set -euo pipefail
skip=${1:?무관한 파일 패턴이 필요하다}
keep=${2:-}
[ -n "${BASE_REF:-}" ] || { echo "run=true"; exit 0; }
git fetch -q --depth=1 origin "$BASE_REF"
changed=$(git -c core.quotePath=false diff --name-only --no-renames FETCH_HEAD HEAD)
echo "$changed" >&2
matching() { grep -E "$@" <<<"$changed" || [ $? -eq 1 ]; }
needed=$(matching -v "$skip")
[ -z "$keep" ] || needed+=$(matching "$keep")
if [ -n "$changed" ] && [ -z "$needed" ]; then
  echo "바뀐 파일이 모두 이 검사와 무관해 건너뜀" >&2
  echo "run=false"
else
  echo "run=true"
fi
