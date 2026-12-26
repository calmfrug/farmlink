#!/usr/bin/env bash
# nginx와 backend 로그의 요청 ID와 시각, 관리자 검색어가 로그에 없는 것을 떠 있는 스택에서 확인한다. 도중에 MySQL과 backend를 멈췄다 다시 띄운다.
# 사용: scripts/check_access_log.sh http://localhost [docker compose에 넘길 인자...]
set -euo pipefail
base=${1:?주소가 필요하다}
shift
compose=(docker compose "$@")
id="log-check-$(date +%s)-$$"
secret="secret$$"

# 로그가 컨테이너 밖으로 나오는 데 잠깐 걸린다.
expect_log() {
  local service=$1 pattern=$2 name=$3 line=""
  for _ in $(seq 10); do
    line=$("${compose[@]}" logs --no-log-prefix --since 5m "$service" | grep -F -- "$id" || true)
    if grep -qE -- "$pattern" <<<"$line"; then
      echo "통과 $name"
      return
    fi
    sleep 1
  done
  echo "::error::$name: $service 로그에 $pattern 이 없다. 찾은 줄: $line"
  exit 1
}

curl -sS -o /dev/null -H "X-Request-Id: $id-api" -e "$base/admin/members?keyword=$secret" "$base/api/admin/members?keyword=$secret"
curl -sS -o /dev/null -H "X-Request-Id: $id-page" -e "$base/login?next=%2Fadmin%2Fmembers%3Fkeyword%3D$secret" "$base/admin/members?keyword=$secret"
curl -sS -o /dev/null -H "X-Request-Id: $id-login" "$base/login?next=%2Fadmin%2Fmembers%3Fkeyword%3D$secret"
curl -sS -o /dev/null -H "X-Request-Id: $id-public" "$base/api/jobs?size=1"
expect_log nginx "\"GET /api/admin/members HTTP/1.1\" .*\"$base/admin/members\" .*$id-api" "관리자 API 로그에 쿼리 없음"
expect_log nginx "\"GET /admin/members HTTP/1.1\" .*\"$base/login\" .*$id-page" "관리자 화면 로그에 쿼리 없음"
expect_log nginx "\"GET /login HTTP/1.1\" .*$id-login" "로그인 뒤 돌아갈 관리자 주소 없음"
expect_log nginx "\"GET /api/jobs\?size=1 HTTP/1.1\" .*$id-public" "공개 API 로그에는 쿼리가 남음"
if "${compose[@]}" logs --since 5m nginx backend | grep -qF -- "$secret"; then
  echo "::error::관리자의 검색어가 로그에 남았다."
  exit 1
fi
echo "통과 관리자의 검색어가 로그에 없음"

# DB가 멈추면 backend가 5초를 기다린 뒤 503을 주고 ERROR를 남긴다. 그 요청을 두 로그에서 찾는다.
trap '"${compose[@]}" up -d --no-recreate --no-deps --wait mysql backend >/dev/null 2>&1' EXIT
"${compose[@]}" stop mysql >/dev/null 2>&1
# 브라우저처럼 요청 ID 없이 보낸다. nginx가 만든 값이 backend를 거쳐 응답 헤더로 돌아온다.
id=$(curl -sS -o /dev/null -D - "$base/api/jobs?size=1" | tr -d '\r' | awk -F': ' 'tolower($1) == "x-request-id" { print $2 }')
[ -n "$id" ] || { echo "::error::응답에 X-Request-Id가 없다."; exit 1; }
time='[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:]{8}'
expect_log nginx "\[$time\+09:00\] .* 503 .* request_time=[0-9.]+ upstream_time=\"[0-9.]+\" request_id=$id\$" "nginx 로그에 시각, 걸린 시간, 요청 ID"
expect_log backend "^$time\.[0-9]{3}\+09:00 ERROR \[$id\]" "backend 로그에 같은 요청 ID"

# backend에 닿지 못하면 nginx가 요청 주소를 오류 로그에도 남긴다. 그 형식은 바꿀 수 없다.
"${compose[@]}" stop backend >/dev/null 2>&1
id="log-check-down-$$"
for path in members jobs; do
  curl -sS -o /dev/null -H "X-Request-Id: $id-$path" "$base/api/admin/$path?keyword=$secret"
  expect_log nginx "\"GET /api/admin/$path HTTP/1.1\" 503 .*$id-$path" "backend가 멈춘 동안 관리자 $path 요청이 접근 로그에 있음"
done
curl -sS -o /dev/null "$base/api/jobs?keyword=$id-public"
expect_log nginx "\[error\] .*$id-public" "공개 API는 오류 로그에 원인이 남음"
if "${compose[@]}" logs --since 5m nginx | grep -qF -- "$secret"; then
  echo "::error::관리자의 검색어가 nginx 오류 로그에 남았다."
  exit 1
fi
echo "통과 관리자의 검색어가 nginx 오류 로그에 없음"
