#!/usr/bin/env bash
# deploy/backup.sh가 만든 백업 하나를 빈 DB에 되살린다. 도중에 실패하면 backend를 띄우지 않고 멈춘다.
# 사용: deploy/restore.sh <백업 폴더>   DB에 테이블이 하나라도 있으면 아무것도 바꾸지 않고 끝난다.
set -euo pipefail
[ $# -eq 1 ] || { echo "사용: deploy/restore.sh <백업 폴더>" >&2; exit 2; }
[ -d "$1" ] || { echo "복구 실패: 백업 폴더가 없다: $1" >&2; exit 1; }
from=$(readlink -f "$1")
cd "$(dirname "$(readlink -f "$0")")/.."

compose=(docker compose --env-file deploy/prod.env -f deploy/docker-compose.yml -f deploy/docker-compose.prod.yml)
gzip -t "$from/db.sql.gz" "$from/uploads.tar.gz" || { echo "복구 실패: 백업 파일이 없거나 깨졌다. 아무것도 바꾸지 않았다: $from" >&2; exit 1; }

"${compose[@]}" up -d --no-build --no-recreate --wait mysql
tables=$("${compose[@]}" exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N "$MYSQL_DATABASE" -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()"')
[ "$tables" = 0 ] || { echo "복구 실패: DB가 비어 있지 않다(테이블 ${tables}개). 아무것도 바꾸지 않았다." >&2; exit 1; }

trap 'echo "복구 실패: 도중에 멈췄다. backend를 띄우지 않았다. DB를 비우고 처음부터 다시 한다." >&2' ERR
"${compose[@]}" stop backend
gunzip -c "$from/db.sql.gz" \
  | "${compose[@]}" exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"'
"${compose[@]}" run --rm --no-deps -T --entrypoint tar backend xzf - -C /data/uploads < "$from/uploads.tar.gz"
trap - ERR
"${compose[@]}" up -d --no-build --no-deps --wait backend nginx
echo "복구했다: $from"
