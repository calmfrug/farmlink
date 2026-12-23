#!/usr/bin/env bash
# 힌트 측정(#610): 통계 설정 네 가지에서 매퍼의 힌트를 하나씩 뺀 쿼리의 계획, 읽은 행, 시간을 잰다.
# 사용: [PERF_POSTS=10000] [PERF_SAMPLES=5] [PERF_POSTS_ONLY=1] scripts/perf-hints.sh
# PERF_SAMPLES: 설정마다 통계를 다시 모으는 횟수. 표본이 달라 계획이 바뀌는지 본다.
# PERF_POSTS_ONLY: 공고 시드만 넣어 회원이 5,000명인 상태에서 잰다.
# 결과: $PERF_OUT/hints-<PERF_POSTS>.tsv (기본 docs/troubleshooting/610-perf-conditions/raw/hints)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="perf610-hints-mysql"
export PERF_OUT="${PERF_OUT:-$ROOT/docs/troubleshooting/610-perf-conditions/raw/hints}"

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
  ./gradlew perfTest --tests '*HintPerfTest'
echo "결과: $PERF_OUT/hints-${PERF_POSTS:-10000}${PERF_POSTS_ONLY:+-posts-only}.tsv"
