#!/usr/bin/env bash
# 앱과 DB 사이의 지연에 따른 일 배치 측정(#610): 시드를 넣은 MySQL 앞에 지연 프록시를 두고 일일 Job을 한 번 돌려 step마다 시간을 잰다.
# 사용: PERF_LABEL=<이름> [PERF_DELAY_US=150] scripts/perf-latency.sh
# PERF_DELAY_US: 한 방향 지연(us). 왕복은 두 배가 는다. 0이면 프록시만 거치고, 주지 않으면 프록시 없이 바로 붙는다.
# 결과: $PERF_OUT/<PERF_LABEL>.txt (기본 docs/troubleshooting/610-perf-conditions/raw/latency)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="perf610-latency-mysql"
export PERF_OUT="${PERF_OUT:-$ROOT/docs/troubleshooting/610-perf-conditions/raw/latency}"
export PERF_LABEL="${PERF_LABEL:-latency}"

cleanup() { docker rm -fv "$NAME" >/dev/null 2>&1 || true; }
trap cleanup EXIT
cleanup

docker run -d --name "$NAME" -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=farmlink \
  -p 127.0.0.1::3306 mysql:8.4 \
  --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci \
  --default-time-zone=+09:00 --max-connections=500 >/dev/null
for _ in $(seq 1 90); do
  if docker exec "$NAME" mysql -h127.0.0.1 -uroot -proot -e 'SELECT 1' >/dev/null 2>&1; then break; fi
  sleep 2
done
docker exec "$NAME" mysql -h127.0.0.1 -uroot -proot -e 'SELECT 1' >/dev/null 2>&1
PORT="$(docker port "$NAME" 3306/tcp | head -1 | sed 's/.*://')"

mkdir -p "$PERF_OUT"
cd "$ROOT/backend"
PERF_JDBC_URL="jdbc:mysql://127.0.0.1:$PORT/farmlink?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&allowPublicKeyRetrieval=true&useSSL=false" \
  ./gradlew perfTest --tests '*BatchLatencyPerfTest'
echo "결과: $PERF_OUT/$PERF_LABEL.txt"
