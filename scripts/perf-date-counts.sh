#!/usr/bin/env bash
# 날짜별 공고 수 측정(#809): 일회용 MySQL에 공고를 넣고 조건마다 시간, 읽은 행, 계획을 잰다.
# 사용: [PERF_POSTS=166667] [PERF_WORK_DAYS=14] [PERF_OUT=경로] scripts/perf-date-counts.sh
# PERF_POSTS: 전체 공고 수. OPEN은 그중 60%다.
# PERF_WORK_DAYS: 모든 공고의 작업일 수(1~14). 없으면 시드대로 1~3일이다.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="${PERF_CONTAINER:-perf809-dates-mysql}"
export PERF_OUT="${PERF_OUT:-$ROOT/docs/troubleshooting/809-date-counts/raw}"

cleanup() { docker rm -fv "$NAME" >/dev/null 2>&1 || true; }
trap cleanup EXIT
cleanup

docker run -d --name "$NAME" -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=farmlink \
  -p 127.0.0.1::3306 mysql:8.4 \
  --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci \
  --default-time-zone=+09:00 >/dev/null
for _ in $(seq 1 90); do
  if docker exec "$NAME" mysql -h127.0.0.1 -uroot -proot -e 'SELECT 1' >/dev/null 2>&1; then break; fi
  sleep 2
done
PORT="$(docker port "$NAME" 3306/tcp | head -1 | sed 's/.*://')"

cd "$ROOT/backend"
PERF_JDBC_URL="jdbc:mysql://127.0.0.1:$PORT/farmlink?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&allowPublicKeyRetrieval=true&useSSL=false" \
  ./gradlew perfTest --tests '*DateCountPerfTest'
cat "$PERF_OUT/date-counts-${PERF_POSTS:-166667}${PERF_WORK_DAYS:+-${PERF_WORK_DAYS}days}.tsv"
