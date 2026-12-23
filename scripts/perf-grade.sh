#!/usr/bin/env bash
# 등급 배치 측정(#432): 넓은 시드를 넣은 MySQL에서 GRADE step의 시간, 서버 실행 시간, 쿼리 수, 등급 결과 해시를 잰다. PERF_USER_MS가 있으면 회원 행을 잠그는 사용자 요청(MemberService#updateMe)을 그 간격으로 함께 보낸다.
# 사용: PERF_LABEL=<이름> [PERF_REPEAT=3] [PERF_NORESET=1] [PERF_DAILY=1] [PERF_HOLD_LOCK=1] [PERF_USER_MS=2 PERF_USER_THREADS=4] [PERF_DISPUTES=3000] [PERF_DELAY_US=500] scripts/perf-grade.sh
# PERF_DAILY: 등급을 초기화하지 않고 targetDate를 하루씩 올리며 어제까지 돌린다(이어지는 일일 실행).
# PERF_NORESET: 1번째 이후 실행에서 등급을 초기화하지 않는다. 같은 targetDate를 다시 돌리므로 변경 0명인 전체 산정이다. PERF_HOLD_LOCK: 대상 회원 한 명의 행을(등급을 초기화하는 실행에서는 지난 실행에서 등급이 바뀐 회원 가운데 한 명) 다른 연결이 `FOR UPDATE`로 잡은 채 Job을 돌린다. 배치는 등급이 바뀌는 회원만 잠그므로(#438) 잡힌 회원의 등급이 그대로면 잠금 대기가 생기지 않는다. 결과의 `Innodb_row_lock_waits`로 대기가 있었는지 확인한다.
# PERF_DELAY_US: 앱과 DB 사이에 넣는 한 방향 지연(us, #638). 왕복은 두 배가 는다. 0이면 프록시만 거친다. 주면 결과의 `window proxy`에 왕복 수, DB가 답하는 데 쓴 시간, 프록시가 늦게 넘긴 시간을 적는다. 앱의 모든 연결을 합친 값이라 PERF_USER_MS의 요청도 들어 있다.
# 결과: $PERF_OUT/<PERF_LABEL>.txt (기본 docs/troubleshooting/432-grade-batch/raw)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="perf432-mysql"
export PERF_OUT="${PERF_OUT:-$ROOT/docs/troubleshooting/432-grade-batch/raw}"
export PERF_LABEL="${PERF_LABEL:-grade}"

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
  ./gradlew perfTest --tests '*GradePerfTest'
echo "결과: $PERF_OUT/$PERF_LABEL.txt"
