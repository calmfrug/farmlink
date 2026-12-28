#!/usr/bin/env bash
# nginx가 만드는 429와 413이 JSON으로 나가는지 떠 있는 스택에서 확인한다. 로그인 제한(초당 1번, 한꺼번에 21번)을 다 쓴다.
# 사용: .github/scripts/check_edge_errors.sh http://localhost
set -euo pipefail
base=${1:?주소가 필요하다}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

expect() {
  local status=$1 code=$2 actual
  actual="$(cat "$tmp/status") $(jq -r .code "$tmp/body" 2>/dev/null || echo 'JSON 아님')"
  if [ "$actual" != "$status application/json; charset=utf-8 $code" ]; then
    echo "::error::$status $code JSON이 아니다: $actual"
    head -c 500 "$tmp/body"
    exit 1
  fi
  echo "통과 $status $code"
}
request() {
  curl -sS -o "$tmp/body" -w '%{http_code} %{content_type}' "$@" >"$tmp/status"
}

head -c $((10 * 1024 * 1024 + 1)) /dev/zero >"$tmp/large"
request -F "files=@$tmp/large" "$base/api/jobs/1/files"
expect 413 PAYLOAD_TOO_LARGE

for _ in $(seq 40); do
  request -X POST "$base/api/auth/login"
  if grep -q '^429 ' "$tmp/status"; then break; fi
done
expect 429 TOO_MANY_REQUESTS
