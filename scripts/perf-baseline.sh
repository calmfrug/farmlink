#!/usr/bin/env bash
# 성능 기준값 측정(#431): 넓은 시드를 넣은 MySQL에서 목록·후보 쿼리와 일일 배치를 잰다.
# 사용: [PERF_TEST=PerfBaselineTest] scripts/perf-baseline.sh   (Docker 필요. 컨테이너는 끝나면 지운다.)
# PERF_TEST=ScanLimitPerfTest는 검색이 살피는 범위의 상한을 잰다(#660). 공고 수는 PERF_POSTS로 정한다.
# 쿼리마다 버퍼 풀을 비운 뒤 한 번 더 재서 디스크에서 읽은 페이지와 시간을 남긴다(#610).
# 결과: $PERF_OUT/results.txt (기본 docs/troubleshooting/431-perf-baseline/raw)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="perf431-mysql"
OUT="${PERF_OUT:-$ROOT/docs/troubleshooting/431-perf-baseline/raw}"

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

mkdir -p "$OUT"
{
  git -C "$ROOT" rev-parse HEAD
  git -C "$ROOT" status --short -- backend scripts | sed 's/^/dirty /'
  date
  uname -srm
  sysctl -n hw.ncpu 2>/dev/null || nproc
} > "$OUT/machine.txt"

cd "$ROOT/backend"
PERF_OUT="$OUT" \
PERF_JDBC_URL="jdbc:mysql://127.0.0.1:$PORT/farmlink?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&allowPublicKeyRetrieval=true&useSSL=false" \
  ./gradlew perfTest --tests "*${PERF_TEST:-PerfBaselineTest}"
echo "결과: $OUT"
