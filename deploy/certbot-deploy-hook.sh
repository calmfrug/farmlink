#!/usr/bin/env bash
# certbot이 인증서를 발급하거나 갱신한 뒤 root로 부른다. RENEWED_LINEAGE는 certbot이 넣는 인증서 폴더다.
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."
: "${RENEWED_LINEAGE:?certbot이 넣는 RENEWED_LINEAGE가 없다}"

compose=(docker compose --env-file deploy/prod.env -f deploy/docker-compose.yml -f deploy/docker-compose.prod.yml)
# nginx 컨테이너의 그룹 101만 읽게 한다.
install -d -m 0750 -g 101 deploy/certs
install -m 0640 -g 101 "$RENEWED_LINEAGE/fullchain.pem" deploy/certs/fullchain.pem
install -m 0640 -g 101 "$RENEWED_LINEAGE/privkey.pem" deploy/certs/privkey.pem

running=$("${compose[@]}" ps --status running --quiet nginx)
if [ -n "$running" ]; then
  "${compose[@]}" exec -T nginx nginx -s reload
fi
