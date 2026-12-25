#!/usr/bin/env bash
# 힌트 측정(#610): 통계 설정 네 가지에서 매퍼의 힌트를 하나씩 뺀 쿼리의 계획, 읽은 행, 시간을 잰다.
# 사용: [PERF_POSTS=10000] [PERF_SAMPLES=5] [PERF_SEED=full] [PERF_WORKERS=4000] scripts/perf-hints.sh
# PERF_SAMPLES: 설정마다 통계를 다시 모으는 횟수. 표본이 달라 계획이 바뀌는지 본다.
# PERF_SAMPLES의 짝수 번째 표본은 버퍼 풀을 8 MB로 줄였다 되돌린 직후에 계획을 본다. full 시드는 알림 표를 읽어 남은 페이지도 밀어낸다.
# PERF_SEED: full은 회원 5만 명 시드 전체, posts는 공고 시드만 넣는다. posts의 작업자 수는 PERF_WORKERS(기본 4000)로 정한다. 구인자는 1,000명이다. seekers는 posts에 구직 글 10만 건을 더하고 구직 글 검색만 잰다.
# PERF_CASES: 잴 쿼리 이름의 정규식(기본 전체).
# 결과: $PERF_OUT/hints-<PERF_POSTS>-<PERF_SEED>.tsv (기본 docs/troubleshooting/610-perf-conditions/raw/hints)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="${PERF_CONTAINER:-perf610-hints-mysql}"
export PERF_OUT="${PERF_OUT:-$ROOT/docs/troubleshooting/610-perf-conditions/raw/hints}"

cleanup() { docker rm -fv "$NAME" >/dev/null 2>&1 || true; }
trap cleanup EXIT
cleanup

docker run -d --name "$NAME" -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=farmlink \
  -p 127.0.0.1::3306 mysql:8.4 \
  --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci \
  --default-time-zone=+09:00 --max-connections=500 --innodb-buffer-pool-chunk-size=1M >/dev/null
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
echo "결과: $PERF_OUT/hints-${PERF_POSTS:-10000}-${PERF_SEED:-full}*.tsv"
