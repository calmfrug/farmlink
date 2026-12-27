#!/usr/bin/env bash
# DB와 사진을 날짜가 붙은 폴더 하나에 백업한다.
# 사용: deploy/backup.sh            시점을 맞추려고 그동안 backend를 멈춘다. 배포 전에 쓴다.
#       deploy/backup.sh --online   backend를 멈추지 않는다. farmlink-backup.timer가 매일 부른다.
# 바꿀 수 있는 값: BACKUP_DIR(절대경로, 기본 ~/farmlink-backup, --online은 그 아래 daily), BACKUP_KEEP(남길 개수, 기본 3, --online은 7)
# 종료: 0 백업했고 backend가 떴다, 그 밖은 실패. 실패해도 지난 백업은 지우지 않는다.
set -euo pipefail
umask 077
cd "$(dirname "$(readlink -f "$0")")/.."

compose=(docker compose --env-file deploy/prod.env -f docker-compose.yml -f deploy/docker-compose.prod.yml)
case "$*" in
  "") online= dir=${BACKUP_DIR:-$HOME/farmlink-backup} keep=${BACKUP_KEEP:-3} ;;
  --online) online=1 dir=${BACKUP_DIR:-$HOME/farmlink-backup/daily} keep=${BACKUP_KEEP:-7} ;;
  *) echo "사용: deploy/backup.sh [--online]" >&2; exit 2 ;;
esac
[[ "$keep" =~ ^[1-9][0-9]*$ ]] || { echo "백업 실패: BACKUP_KEEP은 1 이상의 정수다: $keep" >&2; exit 2; }
[[ "$dir" = /* ]] || { echo "백업 실패: BACKUP_DIR은 절대경로다: $dir" >&2; exit 2; }

mkdir -p "$dir"
exec 9>"$dir/.lock"
flock -n 9 || { echo "백업 실패: 다른 백업이 돌고 있다." >&2; exit 1; }

target="$dir/$(date +%Y%m%d-%H%M%S)"
[ ! -e "$target" ] || { echo "백업 실패: $target 이 이미 있다." >&2; exit 1; }
partial="$dir/.partial"
rm -rf "$partial"
mkdir "$partial"

finish() {
  status=$?
  set +e
  trap '' INT TERM HUP PIPE
  # 디스크가 차서 실패했으면 자리를 비운 뒤에 띄운다.
  rm -rf "$partial"
  if [ -z "$online" ]; then start_backend; fi
  [ -d "$target" ] || echo "백업 실패: 새 백업을 만들지 못했다. 지난 백업은 그대로다." >&2
  exit "$status"
}
start_backend() {
  # Compose는 무시하게 둔 신호도 받아 스스로 취소한다. set -m으로 프로세스 그룹을 나눠 Ctrl-C가 닿지 않게 한다.
  # 멈추는 도중에 끊겼으면 아직 떠 있는 것처럼 보이므로 끝까지 멈춘 뒤에 띄운다.
  set -m
  { "${compose[@]}" stop backend; "${compose[@]}" up -d --no-build --no-deps --no-recreate --wait backend; } < /dev/null > /dev/null 2>&1 &
  if ! wait $!; then
    echo "backend를 다시 띄우지 못했다. docker ps와 backend 로그를 확인한다." >&2
    [ "$status" -ne 0 ] || status=1
  fi
}
trap finish EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

if [ -z "$online" ]; then "${compose[@]}" stop backend; fi
"${compose[@]}" exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot --single-transaction --no-tablespaces --set-gtid-purged=OFF "$MYSQL_DATABASE"' \
  | gzip > "$partial/db.sql.gz"
"${compose[@]}" run --rm --no-deps -T --entrypoint tar backend czf - -C /data/uploads . > "$partial/uploads.tar.gz" || {
  # tar는 읽는 동안 사진이 생기거나 지워지면 나머지를 모두 담고 1로 끝난다. 담다가 끊긴 파일은 아래 gzip 검사가 거른다.
  status=$?
  [ -n "$online" ] && [ "$status" -eq 1 ] || exit "$status"
}
gzip -t "$partial/db.sql.gz" "$partial/uploads.tar.gz"
mv "$partial" "$target"
echo "백업했다: $target"

backups=("$dir"/20[0-9][0-9][0-9][0-9][0-9][0-9]-[0-9][0-9][0-9][0-9][0-9][0-9])
for ((i = 0; i < ${#backups[@]} - keep; i++)); do
  [ "${backups[i]}" != "$target" ] || continue
  rm -rf "${backups[i]}"
  echo "오래된 백업을 지웠다: ${backups[i]}"
done
