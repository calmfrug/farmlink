#!/usr/bin/env bash
# 오전 9시 푸시 측정(#607): 보낼 차례인 알림 17,000건을 가짜 채널로 모두 보낼 때까지의 시간, 문장 수, 커넥션 수를 잰다. 실패 1%, 구독 만료 0.1%다.
# 사용: PERF_LABEL=<이름> [PERF_PUSH_CONCURRENCY=8] [PERF_PUSH_ROWS=17000] [PERF_PUSH_DELAY_MS=100] [PERF_PUSH_SERVERS=2] [PERF_PUSH_HTTP=1] scripts/perf-push.sh
# PERF_PUSH_SERVERS: 발송기를 그 수만큼 함께 돌려 같은 알림이 두 번 가는지 본다. PERF_PUSH_HTTP: 실제 채널로 암호화해 로컬 HTTP 서버에 보낸다.
# 결과: $PERF_OUT/<PERF_LABEL>.txt (기본 docs/troubleshooting/607-concurrent-push/raw)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export PERF_OUT="${PERF_OUT:-$ROOT/docs/troubleshooting/607-concurrent-push/raw}"
export PERF_LABEL="${PERF_LABEL:-push}"
NAME="perf607-mysql-$PERF_LABEL"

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
  ./gradlew perfTest --tests '*PushSendPerfTest'
echo "결과: $PERF_OUT/$PERF_LABEL.txt"
