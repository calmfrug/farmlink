#!/usr/bin/env bash
# 등급 배치 측정(#432): 넓은 시드를 넣은 MySQL에서 GRADE step의 시간, 서버 실행 시간, 쿼리 수, 등급 결과 해시를 잰다. PERF_USER_MS가 있으면 회원 행을 잠그는 사용자 요청(MemberService#updateMe)을 그 간격으로 함께 보낸다.
# 사용: PERF_LABEL=<이름> [PERF_REPEAT=3] [PERF_USER_MS=2 PERF_USER_THREADS=4] scripts/perf-grade.sh
# 결과: $PERF_OUT/<PERF_LABEL>.txt (기본 docs/troubleshooting/432-grade-batch/raw)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="perf432-mysql"
export PERF_OUT="${PERF_OUT:-$ROOT/docs/troubleshooting/432-grade-batch/raw}"
export PERF_LABEL="${PERF_LABEL:-grade}"

cleanup() { docker rm -f "$NAME" >/dev/null 2>&1 || true; }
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
  ./gradlew perfTest --tests '*GradePerfTest'
echo "결과: $PERF_OUT/$PERF_LABEL.txt"
