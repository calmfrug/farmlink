# 공고 검색 EXPLAIN

`GET /api/jobs`가 쓰는 쿼리(`JobMapper.xml`의 `search`, `countSearch`)와 기대 인덱스, 1만 건 시드의 EXPLAIN 결과다.

공통 조건: `j.status = 'OPEN'`, 작성자 `m.status = 'ACTIVE'`(`member` 기본키 조인).

## 시드와 확인 방법
- 시드: `backend/src/test/resources/db/perf/job_post_10k.sql`. 공고 10,000건(품목 6개·작업 종류 10개 균등, 세부 작업은 3건 중 1건, 설명은 모든 공고(검색어 낱말은 아래 "시드의 검색어"), OPEN 60%, HIDDEN 15%, CLOSED 10%, COMPLETED 10%, CANCELED 5%), 임시로 가려진 공고(`blinded_at`) 0건, 지역 17개 균등, 구인자 1,000명(공고 10건당 1명), 작업자 4,000명. 넣은 뒤 `ANALYZE TABLE`을 돈다.
- 테스트: `JobSearchExplainTest`. Testcontainers MySQL 8.4의 별도 DB에 Flyway 마이그레이션과 시드를 넣는다. MyBatis가 만든 실제 SQL에 `EXPLAIN`을 붙여 `j`(job_post) 행의 key를 단언한다. 목록은 페이지를 먼저 고르는 안쪽 쿼리의 `j`를 본다(#580). 기본 건수는 비로그인과 로그인(`viewerId`가 있어 차단 서브쿼리가 붙는다) 두 경우에 `j`의 type·Extra와 `m`(member) 행의 type·key도 단언한다. 지역+기간 조건은 `regionCode = 47`, `dateFrom = 오늘`, `dateTo = 오늘 + 14일`이다. 정렬은 기본값 `latest`다. 정렬 4개의 기본 목록은 비로그인과 로그인 두 경우에 안쪽 쿼리 `j`의 key와 filesort 유무를 단언한다(#602, 아래 "정렬별 계획").
- 테스트는 시드를 넣을 때마다 통계 표본이 달라 rows 값이 조금씩 바뀐다. 아래 rows는 한 번 실행한 값이다.
- 아래 rows와 응답 시간은 목록·건수 쿼리에 임시 가림 조건(`j.blinded_at IS NULL`, S124)이 들어간 뒤 다시 잰 값이다(2026-12-15). 시드에 가려진 공고가 없어 조건이 거르는 행은 0건이다. 기본 건수의 계획은 #581에서 인덱스를 바꾼 뒤의 값이다(2026-12-21).

## 결과

| 쿼리 | 기대 인덱스 (ERD `job_post`) | table | type | key | rows | Extra |
|---|---|---|---|---|---|---|
| 기본 목록 `search` | `idx_job_post_status_created (status, created_at, id)` | j | ref | `idx_job_post_status_created` | 5005 | Using where; Backward index scan |
| | | f | ref | `idx_job_post_file_job_post_id` | 1 | Using index |
| 일당 높은순 목록 `search` (`wageDesc`) | `idx_job_post_status_daily_wage (status, daily_wage, id)` (V44, ADR-110) | j | ref | `idx_job_post_status_daily_wage` | 4981 | Using where; Backward index scan |
| 기본 건수 `countSearch` | `idx_job_post_status_blinded_poster (status, blinded_at, poster_id)`, 공고를 인덱스만으로 읽는 조인 (ADR-036, #581) | j | ref | `idx_job_post_status_blinded_poster` | 4984 | Using where; Using index |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| 기본 건수(로그인, 차단 서브쿼리 포함) | 같음 | j | ref | `idx_job_post_status_blinded_poster` | 4984 | Using where; Using index |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| | | `<subquery2>` | eq_ref | `<auto_distinct_key>` | 1 | Using where; Not exists |
| | | `<subquery3>` | eq_ref | `<auto_distinct_key>` | 1 | Using where; Not exists |
| | | b | ref | `uk_member_block_active` | 1 | Using where |
| | | b | ref | `idx_member_block_high_released` | 1 | Using index condition |
| 지역 + 기간 목록 `search` | `idx_job_post_region_status_first_work_date (region_code, status, first_work_date)` | j | range | `idx_job_post_region_status_first_work_date` | 100 | Using index condition; Using where; Using filesort |
| | | f | ref | `idx_job_post_file_job_post_id` | 1 | Using index |
| 지역 + 기간 건수 `countSearch` | `idx_job_post_region_status_first_work_date` | j | range | `idx_job_post_region_status_first_work_date` | 100 | Using index condition; Using where |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |

- 목록 표의 `j`는 안쪽 쿼리의 행이다. #580부터 목록은 안쪽에서 `j`와 `m`만으로 20건을 고르고, 바깥에서 고른 공고를 기본키로 다시 읽어 코드명과 통계를 붙인다(아래 "페이지를 먼저 고르기").
- 기본 목록: 인덱스를 거꾸로 읽어 `created_at DESC, id DESC` 순서를 그대로 얻는다. filesort가 없고 LIMIT 20에서 멈춘다. rows는 옵티마이저 추정값이다.
- 기본 건수: `STRAIGHT_JOIN member`로 `job_post`를 먼저 읽는다. OPEN이고 가려지지 않은 공고를 `idx_job_post_status_blinded_poster`만으로 읽고(Using index) 공고마다 작성자를 기본키로 붙여 `m.status`를 거른다. 검색 조건이 하나도 없을 때만 `FORCE INDEX`로 이 인덱스를 고정한다(아래 "기본 건수의 인덱스"). 읽는 양은 OPEN 공고 수에 묶인다. 조인 순서를 고정했으므로 회원 수는 계획에 들어가지 않는다. 로그인 사용자의 차단 `NOT IN` 서브쿼리는 `j.poster_id`에 걸려 공고를 읽은 뒤 거르는 antijoin(Not exists)으로 붙고 앞의 두 행은 그대로다. `JobSearchExplainTest`가 시드 분포의 비로그인·로그인 건수 계획을 단언한다.
- 조인 순서를 옵티마이저에 맡기면 기본 건수 계획이 회원 수에 따라 바뀌었다. 이 시드에서는 `member`를 `(member_type, status)` 인덱스로 훑고 회원마다 `job_post (poster_id, status)`만 읽었다(회원 수만큼 읽는다). 작업자 50,000명 분포에서는 `j`를 `idx_job_post_status_created`로 커버링 없이 읽었다. 그 사이 분포(회원 1만~2만 명대)에서는 실행마다, 같은 통계에서도 버퍼 풀 상태에 따라 둘 중 하나를 골랐다. 그래서 인덱스와 조인 순서 고정을 함께 넣었다(ADR-036).
- 지역 + 기간: 지역과 상태로 범위를 좁힌 뒤 `first_work_date <= dateTo`를 인덱스 조건으로 거른다. 목록은 남은 약 100행을 정렬한다(filesort).
- 작업자 없이 구인자만 넣으면(회원 테이블이 아주 작으면) 기본 목록도 `member`를 먼저 읽고 `(poster_id, status)`로 조인해 임시 테이블과 filesort를 쓴다. 구인자 수와는 무관했다(구인자 20·100·500·1,000명, 작업자 0명 모두 같은 계획). 작업자를 넣은 분포에서는 기본 목록 key가 `idx_job_post_status_created`였다.

## 기본 건수의 인덱스 (#581)
임시 가림 조건(`blinded_at IS NULL`)이 붙은 뒤 건수 쿼리는 공고마다 테이블 행을 읽었다. `(status, poster_id)` 인덱스에 `blinded_at`이 없었기 때문이다. 가려진 공고가 0건이어도 그랬다. V42가 이 인덱스를 `(status, blinded_at, poster_id)`로 바꿨다.

| 건수 쿼리 | 공고 | 시간 (ms) | Handler_read | 버퍼 풀 읽기 |
|---|---|---|---|---|
| 조건 없음 | 1만 건 | 4.22 → 1.06 | 12,017 → 6,601 | 30,228 → 1,589 |
| 조건 없음, 로그인 | 1만 건 | 4.76 → 1.48 | 24,003 → 7,803 | 30,236 → 1,597 |
| 작성자 `구인자771` | 1만 건 | 4.76 → 1.35 | 12,001 → 6,601 | 30,228 → 1,589 |
| 조건 없음 | 10만 건 | 48.39 → 10.41 | 120,017 → 66,001 | 361,183 → 14,922 |
| 조건 없음, 로그인 | 10만 건 | 54.72 → 14.31 | 240,003 → 78,003 | 361,191 → 14,930 |
| 작성자 `구인자771` | 10만 건 | 51.86 → 13.11 | 120,001 → 66,001 | 361,183 → 14,922 |

- 조건: MySQL 8.4.13 일회용 컨테이너(버퍼 풀 128 MiB), 마이그레이션 V1~V41과 시드, 데이터를 모두 버퍼 풀에 올린 뒤 9번 실행한 중앙값이다. 앱과 HTTP는 포함하지 않고 동시 요청은 없었다(2026-12-21). 위 표의 값은 힌트 없이 잰 것이고 힌트가 있을 때와 같은 계획이다.
- 힌트: 공고 수, 가려진 비율, 이전 인덱스 유무를 바꾼 36개 DB에서 힌트 없는 쿼리는 34번 새 인덱스를 골랐고 2번은 다른 상태 인덱스를 골랐다. 그래서 조건이 없는 건수에는 힌트를 붙인다.
- 조건이 있는 건수에는 이 힌트를 붙이지 않는다(위치 조건이 있는 건수의 다른 힌트는 아래 #615). 이 힌트를 주면 지역 건수가 10만 건에서 4.02 ms에서 39.52 ms가 된다.
- `job_post`를 읽는 다른 쿼리까지 58개의 계획을 전후로 견줬다. 이전 인덱스를 쓰던 관리자 공고 건수(OPEN) 하나가 `idx_job_post_status_location`만 읽는 계획으로 바뀌었고 시간은 0.39 ms와 0.40 ms다.
- 목록이 한 쪽을 채우지 못하면 건수 쿼리를 실행하지 않는다. 전체 건수는 `offset + 행 수`다. 이 처리는 모든 페이지 목록에 적용한다.
- 위 값은 끝까지 셀 때다. #603부터 이 건수는 1,000건에서 멈춘다(아래 "커서로 넘기기 (#603)").

## 정렬별 계획 (#602)
정렬 4개에 자주 쓰는 필터를 붙여 목록의 계획과 시간을 쟀다. V44가 일당 높은순 인덱스 `idx_job_post_status_daily_wage (status, daily_wage, id)`를 더했다(ADR-110). 아래는 OPEN 공고 10만 건 시드의 목록 시간(ms)이다. 화살표 왼쪽이 V44 전, 오른쪽이 V44 뒤다. FS는 안쪽 쿼리의 `j` 행에 `Using filesort`가 있다는 뜻이다.

| 필터 | latest | wageDesc | workDateAsc | distanceAsc |
|---|---|---|---|---|
| none | 0.35 → 0.43 | 51.77 FS → 0.35 | 0.35 → 0.32 | 0.84 FS → 0.93 FS |
| viewer | 0.40 → 0.40 | 51.72 FS → 0.49 | 0.34 → 0.38 | 0.94 FS → 0.93 FS |
| region | 0.58 → 0.59 | 6.41 FS → 0.61 | 0.30 → 0.33 | 0.65 FS → 0.69 FS |
| crop | 0.41 → 0.39 | 49.57 FS → 3.24 | 0.32 → 0.31 | 0.72 FS → 0.69 FS |
| workType | 0.38 → 0.38 | 49.58 FS → 13.83 | 0.35 → 0.30 | 0.60 FS → 0.59 FS |
| minWage | 0.40 → 0.39 | 46.24 FS → 0.35 | 0.43 → 0.43 | 0.84 FS → 0.83 FS |
| period | 0.37 → 0.38 | 50.07 FS → 0.41 | 0.36 → 0.34 | 0.87 FS → 0.83 FS |
| region+period | 2.26 FS → 2.27 FS | 2.10 FS → 2.28 FS | 0.31 → 0.32 | 2.01 FS → 2.04 FS |
| region+viewer | 0.62 → 0.59 | 6.73 FS → 0.68 | 0.34 → 0.35 | 0.78 FS → 0.70 FS |
| minWage+viewer | 0.47 → 0.42 | 46.65 FS → 0.38 | 0.39 → 0.40 | 0.86 FS → 0.92 FS |
| location | 27.76 → 28.81 | 0.87 FS → 23.07 | 26.87 → 28.14 |  |

- 조건: MySQL 8.4.13 일회용 컨테이너(버퍼 풀 128 MiB), 마이그레이션 V1~V43과 시드, 같은 쿼리를 9번 실행한 중앙값이다. 앱과 HTTP는 포함하지 않고 동시 요청은 없었다(2026-12-22).
- 시드: `job_post_10k.sql`에서 개수만 늘렸다. 공고 166,667건(OPEN 100,001건), 구인자 1만 명, 작업자 4만 명이다. 1만 건(OPEN 6천 건)과 10만 건(OPEN 6만 건) 시드에서도 바뀐 방향이 같다. 1만 건의 wageDesc 기본 목록은 2.99 ms에서 0.32 ms가 됐다.
- 필터 값: viewer는 작업자 한 명의 로그인(차단 서브쿼리), region은 `47`, crop은 `FRUIT`, workType은 `HARVEST`, minWage는 140,000원, period는 오늘부터 14일, location은 (37.5, 127.0)에서 반경 10 km다. distanceAsc는 모든 행에 location을 함께 넣었다.
- 응답: 모든 목록과 건수의 결과(행과 순서)가 V44 전후로 같다.
- wageDesc: OPEN 공고를 모두 읽고 정렬하던 계획이 인덱스를 거꾸로 읽어 20건에서 멈추는 계획이 됐다. crop·workType에서 더 읽는 것은 시드가 일당과 작물·작업을 모두 공고 번호의 나머지로 정해서 높은 일당 공고에 그 작물·작업이 드물기 때문이다(workType `HARVEST`는 16,947행).
- 남는 filesort
  - 지역 + 기간: `(region_code, status, first_work_date)`로 좁힌 1,636행을 정렬한다(약 2.3 ms). 지역과 정렬 조합마다 인덱스를 더하지 않았다. 인덱스 하나가 이 시드에서 약 4.7 MB이고 공고 INSERT와 상태 UPDATE마다 항목을 하나 더 고친다.
  - 1만 건 시드의 지역 필터: latest와 wageDesc가 지역 인덱스로 약 350행을 정렬한다(0.5 ms). OPEN 10만 건에서는 정렬 인덱스를 거꾸로 읽는다.
  - distanceAsc: 의도한 예외다. 거리 계산 값으로 정렬하므로 경계 상자 안의 행을 모두 읽고 정렬한다.
  - `JobSearchExplainTest`는 조건 없음과 로그인 기본 목록에서 latest·wageDesc·workDateAsc에 filesort가 없고 distanceAsc에만 있다고 단언한다.
- 위치 조건과 정렬(location 행): latest·workDateAsc는 전부터 정렬 인덱스 순서로 읽다가 반경 안 20건을 찾으면 멈춘다. V44 뒤에는 wageDesc도 같다. 시드 좌표는 전국에 고르게 흩어져 반경 10 km 안에 OPEN 공고가 68건뿐이라 23,467행을 읽는다(0.87 → 23.07 ms). 1만 건 시드에서는 위치 인덱스로 읽는 계획 그대로다. 좌표가 있는 OPEN 공고 83,335건을 모두 반경 50 km 안에 모은 데이터에서는 반대로 53.18 → 0.58 ms다.
- 위치 인덱스 힌트(이때는 버린 안, 거리순 목록과 건수는 아래 #615에서 바꿨다): 위치 조건이 있을 때 `FORCE INDEX (idx_job_post_status_location)`을 주면 반경 안 공고가 성길 때 빨라지고 빽빽할 때 느려진다. 아래는 V44 뒤의 값(ms)이다.

| 쿼리 | 성김, 힌트 없음 | 성김, 힌트 | 빽빽함, 힌트 없음 | 빽빽함, 힌트 |
|---|---|---|---|---|
| 반경 10 km wageDesc 목록 | 22.92 | 0.78 | 0.56 | 15.87 |
| 반경 10 km distanceAsc 목록 | 0.85 | 0.83 | 55.31 | 17.25 |
| 반경 10 km 건수 | 0.53 | 0.48 | 54.15 | 16.06 |
| 반경 50 km wageDesc 목록 | 1.19 | 4.65 | 0.41 | 143.74 |
| 반경 50 km distanceAsc 목록 | 48.99 | 5.41 | 133.86 | 180.93 |
| 반경 50 km 건수 | 47.80 | 4.92 | 118.61 | 171.26 |

- 새 인덱스만 무시하는 안(`IGNORE INDEX (idx_job_post_status_daily_wage)`, 버린 안): 위치 조건 + wageDesc를 V44 전 계획으로 되돌린다. 이것도 밀도에 따라 뒤집힌다. 새로 만든 성긴 시드에서 반경 10 km는 32.66 → 0.81 ms, 반경 50 km는 1.02 → 49.45 ms다. 빽빽한 데이터에서는 반경 10 km 0.55 → 53.02 ms, 50 km 0.40 → 93.78 ms다. 세 번 잰 값의 중앙값이다. 시드 좌표는 무작위라 새로 만든 시드의 반경 10 km 값이 위 표와 다르다.
- 최소 일당 범위가 좁을 때: 14.5만 원(OPEN 공고의 약 3%)에서 작업일순 목록이 같은 인덱스와 같은 행 수로 읽는데 약 11.0 ms에서 약 13.8 ms가 된다(번갈아 세 번 잰 값). 옵티마이저 트레이스를 보면 새 인덱스의 범위를 먼저 고른다. 그 뒤 LIMIT 20이 작다는 이유(`low_limit`)로 인덱스를 다시 검사해 작업일 인덱스의 range 접근으로 바꾼다. 이 접근은 행마다 `status = 'OPEN'`을 인덱스 조건으로 다시 검사한다. 최신순은 약 0.6 ms에서 0.7 ms다.
- 반경 상한의 한계(#615 전의 기록, 거리순 목록과 건수는 아래에서 고쳤다): 반경은 50 km까지다. 50 km에서 읽는 행은 많으면 OPEN 공고 전체다. 옵티마이저가 경계 상자가 넓다고 보면 위치 인덱스 대신 `idx_job_post_status_created`로 OPEN 공고를 모두 읽는다. 시드에서는 100,272행을 읽고 반경 안 1,527행을 정렬해 49 ms다. 모든 공고가 반경 안이면 83,335행을 정렬해 목록이 136 ms, 건수가 120 ms다.

## 위치 검색의 인덱스 힌트 (#615)
위치 조건이 있는 거리순 목록과 건수에 `FORCE INDEX (idx_job_post_status_location, idx_job_post_region_status_first_work_date)`를 준다. 최소 일당 조건이 있으면 `idx_job_post_status_daily_wage`를 더한다(ADR-111). 옵티마이저가 OPEN 공고를 모두 읽는 계획만 막고, 지역이나 최소 일당이 더 좁으면 그 인덱스를 고르게 둔다. latest·wageDesc·workDateAsc 목록과 위치 조건이 없는 쿼리는 그대로다.

### 좌표 분포
#602의 두 데이터(전국에 고르게 무작위, 한곳에 모두 모음)는 실제 분포가 아니다. 공개 자료로 좌표를 다시 만들었다.
- 시군구 비율: 시군구별 농업경영체 수(농림축산식품부 "지역별 농업경영정보 등록 현황 정보", 2024-01-01, 250개 시군구).
- 시도 합계: 농지 소재지별 농가 수(농림축산식품부 "농업경영체 농지 소재지별 농가 현황", 2020-10-01). 경영체 수는 주소지 기준이라 대도시가 부푼다. 같은 날짜(2020-10-01)의 두 자료에서 서울은 주소지로 19,618건, 농지 소재지로 1,874건이다.
- 시군구 안의 위치: 행정 경계(통계청 2018년 시군구 경계) 안에서 고르게 무작위.
- 한계: 공고가 농가 수에 비례한다고 보았다. 산과 농지를 가리지 않아 실제 마을 단위의 몰림은 들어 있지 않다. 농가 많은 시군구에 더 몰리는 경우는 가중치를 제곱한 데이터로 따로 쟀다.

### 힌트 전후
OPEN 공고 100,001건(좌표 있음 83,335건)의 시간(ms)이다. 화살표 왼쪽이 힌트 없음, 오른쪽이 힌트다. 기준 위치는 공고 표본 300곳을 반경 50 km 안 공고 수로 줄 세워 골랐다.

| 기준 위치 | 50 km 안 공고 | 20 km 목록 | 20 km 건수 | 50 km 목록 | 50 km 건수 |
|---|---:|---|---|---|---|
| 가장 많음 | 10,035 | 50.83 → 6.32 | 49.14 → 5.78 | 62.15 → 27.28 | 59.75 → 25.43 |
| 상위 10% | 8,795 | 5.98 → 5.52 | 4.96 → 4.84 | 58.11 → 25.16 | 55.57 → 21.07 |
| 중앙 | 6,533 | 49.52 → 5.12 | 51.36 → 5.09 | 59.02 → 19.99 | 57.85 → 19.37 |
| 하위 5% | 2,111 | 2.00 → 1.95 | 1.64 → 1.62 | 53.95 → 7.82 | 51.46 → 6.24 |
| 서울시청 | 7,271 | 3.73 → 3.62 | 3.23 → 3.08 | 56.91 → 19.76 | 53.99 → 17.54 |

- 반경 1·3·5·10 km는 힌트가 없어도 위치 인덱스를 쓴다. 시간도 같다.
- 원인: 옵티마이저 트레이스에서 상태 인덱스로 OPEN 공고를 모두 읽는 비용은 늘 15,817이고, 위치 인덱스의 비용은 추정 행 수의 1.1배다. 위치 인덱스의 비용이 15,817을 넘은 경우에만 모두 읽었다. 추정 행 수는 위도 띠의 행 수라서 경도 조건이 줄이지 못한다. 중앙 위치 50 km의 추정은 44,780행(비용 49,244)이고, 실제 위도 띠는 23,062행, 상자 안은 8,450행이다. 실제 띠의 행 수로 계산해도 비용은 15,817보다 크다.
- OPEN 6,000건과 가중치를 제곱한 데이터에서도 50 km는 힌트가 빨랐다(가장 많은 위치의 목록은 각각 4.75 → 1.60 ms, 60.92 → 28.49 ms).

### 다른 조건과 함께 쓸 때
위치 인덱스 하나만 강제하면 더 좁은 인덱스를 막는다. 아래는 가장 많은 위치의 목록(ms)이다. 괄호는 `j`의 인덱스다.

| 반경, 조건 | 힌트 없음 | 위치만 강제 | 고른 힌트 |
|---|---|---|---|
| 20 km, 없음 | 48.92 (created) | 5.83 (location) | 5.83 (location) |
| 50 km, 없음 | 58.98 (created) | 24.29 (location) | 24.80 (location) |
| 50 km, 지역 5곳 | 65.79 (created) | 25.07 (location) | 25.42 (location) |
| 50 km, 지역 47 | 13.66 (region) | 18.00 (location) | 13.39 (region) |
| 50 km, 최소 일당 10만 원 | 60.54 (created) | 24.65 (location) | 25.10 (location) |
| 50 km, 최소 일당 14.5만 원 | 4.16 (daily_wage) | 19.01 (location) | 4.04 (daily_wage) |

- 위치 3곳 × 반경 10·20·50 km × 조건 7개 × 목록과 건수(126가지)에서 고른 힌트는 힌트 없음보다 빠르거나 같다. 비율로 가장 느려진 경우가 0.77 → 0.82 ms이고, 시간 차이는 최대 0.27 ms다. 둘 다 전후 인덱스가 같다. 모든 방식의 결과(행과 순서)가 같다.
- 다른 쿼리: #602의 비교 쿼리 107개(#581의 58개 포함)의 SQL을 전후로 견줬다. 바뀐 것은 거리순 목록과 위치 조건 건수 17개뿐이다. #581의 58개 가운데는 위치 조건 건수 1개다. 나머지는 글자까지 같아 계획이 바뀌지 않는다.
- 일당 인덱스는 최소 일당 조건이 있을 때만 넣는다. 조건 없이 넣으면 그 인덱스로 OPEN 공고를 모두 읽는다(20 km 75.30 ms).
- 남은 한계: 지역 하나와 위치를 함께 쓰면 힌트가 있어도 지역 인덱스를 고른다. 중앙 위치 10 km 목록이 15 ms인데 위치 인덱스로는 1.5 ms다. 힌트 전과 같은 계획이다.
- 남은 한계: 좌표가 있는 OPEN 공고가 모두 반경 50 km 안에 있으면 힌트가 느리다(#602, 목록 133.86 → 180.93 ms).
- 조건: MySQL 8.4.13 일회용 컨테이너(버퍼 풀 128 MiB), 같은 쿼리를 9번 실행한 중앙값을 번갈아 세 번 재서 다시 중앙값을 냈다. 앱과 HTTP는 포함하지 않고 동시 요청은 없었다(2026-12-22).

## 커서로 넘기기 (#603)
공고 검색과 구직 글 검색은 OFFSET 대신 마지막 행의 정렬 값과 id 다음부터 읽는다. 공고 검색의 건수는 첫 쪽에서 1,000건까지만 센다. 구직 글 검색은 화면에 건수가 없어 세지 않는다.

- 환경: MySQL 8.4.13 일회용 컨테이너(버퍼 풀 128 MiB). OPEN 공고 100,001건, OPEN 구직 글 100,000건인 만든 데이터다. 실제 사용자의 데이터가 아니다(2026-12-22).
- 읽은 행은 `Handler_read%`의 합이다. 시간은 7번 잰 중앙값이고 참고값이다. HTTP는 포함하지 않는다. 전후 모두 21건을 읽는다. 동시 요청은 재지 않았다.
- 표는 다른 작업이 없을 때 한 번에 잰 값이다.
- 정렬, 필터, 깊이를 바꾼 목록 88개에서 전후의 id 순서가 모두 같았다.

### 공고 목록
각 칸은 읽은 행 / ms다.

| 정렬, 깊이 | OFFSET | 커서 | 커서를 쓴 쿼리의 `j` |
|---|---|---|---|
| latest, 0 | 316 / 0.49 | 316 / 0.53 | ref `idx_job_post_status_created` |
| latest, 5,000 | 10,316 / 5.23 | 317 / 0.47 | range `idx_job_post_status_created` |
| latest, 50,000 | 100,316 / 47.01 | 317 / 0.56 | range `idx_job_post_status_created` |
| wageDesc, 0 | 296 / 0.47 | 296 / 0.44 | ref `idx_job_post_status_daily_wage` |
| wageDesc, 5,000 | 10,296 / 6.85 | 296 / 0.58 | range `idx_job_post_status_daily_wage` |
| wageDesc, 50,000 | 100,296 / 64.10 | 296 / 0.47 | range `idx_job_post_status_daily_wage` |
| workDateAsc, 0 | 276 / 0.48 | 276 / 0.44 | ref `idx_job_post_status_first_work_date` |
| workDateAsc, 5,000 | 10,276 / 6.70 | 276 / 0.46 | range `idx_job_post_status_first_work_date` |
| workDateAsc, 50,000 | 100,278 / 61.90 | 279 / 0.52 | range `idx_job_post_status_first_work_date` |

조건은 `a < x OR (a = x AND id < y)`다. 작업일 빠른순은 부등호가 `>`다. 세 정렬 모두 filesort가 없다. `JobSearchExplainTest`가 1만 건 시드에서 이 계획을 단언한다.

### 공고 건수

| 조건 | 맞는 공고 | 전부 세기 | 1,000건까지 |
|---|---|---|---|
| 없음 | 100,001 | 106,002 / 16.29 | 2,060 / 0.26 |
| 로그인 | 100,001 | 118,004 / 23.25 | 2,180 / 0.36 |
| 지역 | 5,883 | 11,767 / 8.97 | 3,001 / 1.34 |
| 품목 | 16,666 | 116,668 / 57.46 | 8,003 / 3.34 |
| 기간 | 27,779 | 127,781 / 58.76 | 5,601 / 2.25 |
| 반경 10 km | 55 | 111 / 0.52 | 167 / 0.49 |
| 제목 검색어 | 333 | 100,335 / 48.74 | 100,669 / 47.67 |

맞는 공고가 1,000건보다 적으면 끝까지 읽으므로 줄지 않는다. 검색어 건수는 #604부터 20,000건까지만 살핀다(아래 "검색어로 살피는 범위 (#604)").

### 구직 글 목록

| 깊이 | OFFSET | 커서 |
|---|---|---|
| 0 | 286 / 0.52 | 286 / 0.45 |
| 5,000 | 10,288 / 5.79 | 289 / 0.50 |
| 50,000 | 100,288 / 45.22 | 289 / 0.49 |

건수 쿼리(200,001행, 84.21 ms)는 없앴다.

### 나빠진 값
반경 10 km처럼 결과가 적은 목록의 마지막 쪽은 느려졌다. 전에는 위치 인덱스로 읽었는데 이제 정렬 인덱스를 훑는다. 첫 쪽은 전부터 정렬 인덱스를 훑었고 비용이 비슷하다.

| 반경 10 km, 31번째부터 | OFFSET | 커서 | 첫 쪽 |
|---|---|---|---|
| latest | 368 / 1.03 | 34,028 / 25.61 | 43,306 / 30.07 |
| wageDesc | 362 / 0.93 | 36,404 / 38.18 | 34,229 / 41.54 |
| workDateAsc | 357 / 0.94 | 32,057 / 30.10 | 42,746 / 40.47 |

가까운순은 계산한 거리로 정렬하므로 OFFSET을 그대로 쓰고 1,000건에서 끝낸다.

## 그 밖의 메모
- 기간 조건은 컬럼에 함수를 씌우지 않고 `last_work_date >= ?`, `first_work_date <= ?`로 쓴다.
- `thumbnailFileId`는 `job_post_file (job_post_id, id)` 인덱스로 `MIN(id)`를 구한다(위 표의 `f` 행).
- 정렬별 계획은 위 "정렬별 계획 (#602)"에 있다.

## 검색어로 살피는 범위 (#604)
검색어가 있는 요청은 정렬 순서로 OPEN 공고 20,000건까지만 살핀다. 맞는 공고가 한 쪽을 채우지 못했고 공고가 더 남았으면, 마지막으로 살핀 공고를 가리키는 커서를 준다. "더 보기"를 누르면 그다음 공고부터 이어 찾는다. 빠지는 공고는 없다.

첫 요청에서 실행하는 쿼리 시간의 합이다(ms). 전은 목록과 건수, 후는 끝 찾기와 목록과 건수다. 건수는 한 쪽이 찰 때만 센다.

| 정렬 | 검색어 (맞는 비율) | 10만 전 | 10만 후 | 30만 전 | 30만 후 | 100만 전 | 100만 후 |
|---|---|---:|---:|---:|---:|---:|---:|
| latest | 일손 (모두) | 1.9 | 4.1 | 2.0 | 4.1 | 2.0 | 9.5 |
| latest | 수확 (20%) | 4.7 | 7.0 | 4.7 | 7.2 | 5.0 | 13.5 |
| latest | 급구 (0.2%) | 144.2 | 41.2 | 481.0 | 43.1 | 478.3 | 46.5 |
| latest | 블루베리 (0건) | 146.6 | 33.0 | 454.9 | 34.5 | 1,686.0 | 35.9 |
| latest | 쀍 (1자, 0건) | 154.6 | 34.0 | 457.2 | 34.5 | 1,728.7 | 36.5 |
| wageDesc | 블루베리 (0건) | 219.3 | 46.5 | 686.7 | 47.9 | 5,339.7 | 108.5 |
| workDateAsc | 블루베리 (0건) | 201.1 | 42.8 | 656.2 | 47.0 | 5,199.6 | 93.9 |

- 규모는 OPEN 공고 수다. 전체 공고는 그 1.67배, 회원은 공고의 절반이다. 설명은 150자 안팎이다.
- #466과 같은 시드(OPEN 6만 건, 짧은 설명)에서는 latest 블루베리가 65.6에서 26.9, 급구가 68.6에서 32.7이 됐다.
- 후의 값은 한 번의 요청이다. 10만 건에서 없는 낱말을 끝까지 확인하려면 다섯 번 요청한다.
- 정렬에 맞는 인덱스를 힌트로 정한다. 힌트가 없으면 100만 건의 최신순 건수가 작업일 인덱스를 골라 상한 5만에서 1,434 ms였다. 힌트가 있으면 80 ms다. 필터를 함께 쓸 때의 득실은 [매퍼의 인덱스 힌트와 통계](index-hints.md)에 있다.
- 80개 조합에서 커서로 이은 앞의 60건이 전의 쿼리가 찾은 60건과 같았다.
- 환경은 MySQL 8.4.13 컨테이너(버퍼 풀 256 MB)다. 값은 5번의 중앙값이고 HTTP와 동시 요청은 재지 않았다(2026-12-22).

### 상한을 고른 값
끝 찾기, 목록, 건수가 모두 상한까지 읽는 최악의 요청이다(ms). 기준은 200 ms다.

| 상한 | 30만 latest | 30만 wageDesc | 100만 latest | 100만 wageDesc |
|---:|---:|---:|---:|---:|
| 10,000 | 32 | 118 | 34 | 133 |
| 20,000 | 63 | 150 | 68 | 230 |
| 30,000 | 94 | 138 | 100 | 317 |
| 50,000 | 157 | 224 | 170 | 527 |

### 드문 낱말만 FULLTEXT로 찾는 안
파생 테이블을 먼저 읽도록 순서를 고정하고 쟀다. 목록 쿼리 하나의 시간이다(ms).

| 검색어 | 10만 | 30만 | 100만 |
|---|---:|---:|---:|
| 블루베리 (0건) | 9.3 | 28.1 | 94.5 |
| 드론방제 (0.4%) | 20.6 | 61.7 | 301.7 |
| 수확 (20%) | 96.1 | 406.9 | 1,460.4 |
| 일손 (모두) | 382.1 | 1,505.7 | 5,368.7 |

드문 낱말은 빠르지만 흔한 낱말이 느리다. 1자, 영문, 기호가 든 검색어는 FULLTEXT로 찾을 수 없어 최악이 그대로 남는다. 그래서 쓰지 않는다.

### 기준 위치와 검색어를 함께 쓸 때
상한을 두지 않고 위치 인덱스로 읽는다. 최신순 목록의 시간이다(ms).

| 반경, 검색어 | 10만 전 | 10만 후 | 100만 전 | 100만 후 |
|---|---:|---:|---:|---:|
| 10 km, 블루베리 | 72.7 | 0.9 | 1,198.8 | 8.0 |
| 50 km, 블루베리 | 72.9 | 6.7 | 880.5 | 112.1 |
| 50 km, 일손 | 1.3 | 5.4 | 1.7 | 122.7 |

넓은 반경에서 흔한 낱말은 느려졌다. 전에는 최신 공고부터 읽다가 바로 멈췄고, 이제는 반경 안을 모두 읽는다.

## 검색어 조건 (keyword, searchType)
검색어는 제목·설명·세부 작업·작성자 이름을 `LIKE CONCAT('%', #{keyword}, '%')`로 찾는다(S165에서 S163 이전으로 되돌림, ADR-028, ADR-047, ADR-083 "S164 측정 뒤 다시 정함"). 앞에 `%`가 붙어 인덱스로 범위를 좁히지 못하고 상태 인덱스로 OPEN 공고를 읽으며 `Using where`로 거른다. S163에서 넣은 FULLTEXT(ngram) 문장과 인덱스는 S164 측정 뒤 S165에서 지웠다.

| searchType | 조건 | 인덱스 |
|---|---|---|
| title | `AND j.title LIKE CONCAT('%', #{keyword}, '%')` | 상태 인덱스로 읽고 거른다 |
| content | `AND (j.description LIKE CONCAT('%', #{keyword}, '%') OR j.work_detail LIKE CONCAT('%', #{keyword}, '%'))` | 같음 |
| all | `AND (j.title LIKE CONCAT('%', #{keyword}, '%') OR j.description LIKE CONCAT('%', #{keyword}, '%') OR j.work_detail LIKE CONCAT('%', #{keyword}, '%') OR m.name LIKE CONCAT('%', #{keyword}, '%'))` | 같음 |
| poster | `AND m.name LIKE CONCAT('%', #{keyword}, '%')` | 같음 |

### 시드의 검색어
S164에서 시드에 검색어로 쓸 한글 낱말을 넣었다. 설명은 모든 공고에 `사과 수확`·`배추 정식`·`고추 방제`·`포도 봉지 씌우기`·`딸기 하우스 정리` 중 하나와 `일손을 구합니다`를 넣고, 250건마다 `드론방제 경험자 우대`를 붙인다. 제목은 500건마다 앞에 `급구`를 붙인다. 흔한 낱말은 `일손`(전체), `공고`(제목 전체), `수확`(20%)이다. 드문 낱말은 `드론방제`(40건), `급구`(20건)다. 아래 LIKE 값은 이전 기록을 쓰지 않고 바뀐 시드에서 같은 검색어로 다시 잰 값이다. 이전 기록(`keyword=세부`, 설명 없는 시드)은 시드가 달라 비교하지 않는다.

### EXPLAIN
`JobSearchExplainTest`가 단언한다. 2자 이상 한글 검색어 `일손`의 all·title·content 목록·건수에서 `j`는 key가 `idx_job_post_status_`로 시작하는 상태 인덱스로 읽고 type `fulltext`인 행이 없다. 1자 검색어(`세`)도 `j`가 상태 인덱스로 읽고 `Using where`로 거른다. 아래 EXPLAIN 표의 FULLTEXT 행은 S164 기록(되돌리기 전)이다.

| 쿼리 | 방식 | table | type | key | rows | Extra |
|---|---|---|---|---|---|---|
| 목록 title | FULLTEXT (S164 기록, 되돌리기 전) | j | fulltext | `ft_job_post_title` | 1 | Using where; Ft_hints: no_ranking; Using filesort |
| 건수 title | FULLTEXT (S164 기록, 되돌리기 전) | j | fulltext | `ft_job_post_title` | 1 | Using where; Ft_hints: no_ranking |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| 목록 content | FULLTEXT (S164 기록, 되돌리기 전) | j | fulltext | `ft_job_post_content` | 1 | Using where; Ft_hints: no_ranking; Using filesort |
| 건수 content | FULLTEXT (S164 기록, 되돌리기 전) | j | fulltext | `ft_job_post_content` | 1 | Using where; Ft_hints: no_ranking |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| 목록 all | FULLTEXT (S164 기록, 되돌리기 전) | `<derived7>` | ALL | | 5198 | Using temporary; Using filesort |
| | | j | eq_ref | `PRIMARY` | 1 | Using where |
| | | job_post | fulltext | `ft_job_post_all` | 1 | Using where; Ft_hints: no_ranking |
| | | w | ALL | | 4830 | Using where |
| | | p | ref | `idx_job_post_poster_status` | 9 | Using index |
| | | `<union7,8>` | ALL | | | Using temporary |
| 건수 all | FULLTEXT (S164 기록, 되돌리기 전) | `<derived2>` | ALL | | 5198 | |
| | | j | eq_ref | `PRIMARY` | 1 | Using where |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| | | job_post | fulltext | `ft_job_post_all` | 1 | Using where; Ft_hints: no_ranking |
| | | w | ALL | | 4830 | Using where |
| | | p | ref | `idx_job_post_poster_status` | 9 | Using index |
| 목록 (all·title·content·poster) | LIKE | j | ref | `idx_job_post_status_created` | 4841 | Using where; Backward index scan |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| 건수 (all·title·content) | LIKE | j | ref | `idx_job_post_status_created` | 4841 | Using where |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |

- FULLTEXT 행의 rows 1은 옵티마이저 추정값이다. 실제로는 일치하는 공고를 모두 읽는다.
- title·content 목록은 일치 행을 모은 뒤 `created_at DESC`로 정렬한다(filesort). LIKE 목록은 상태 인덱스를 거꾸로 읽다가 20건을 채우면 멈춘다.
- all은 `UNION` 파생 테이블을 먼저 만들고 `j`를 기본키로 붙인다. 작성자 이름 갈래는 `member`를 전체 읽는다(`w` ALL). 파생 테이블이 정렬 전에 모두 만들어진다.
- 건수 LIKE 계획은 all, title, content가 같다. poster는 공고의 제목과 설명을 읽지 않아 #581부터 `idx_job_post_status_blinded_poster`만으로 읽는다(Using index). poster 건수에는 힌트가 없어 옵티마이저가 고른 계획이고, 테스트로 고정하지 않는다. 목록의 안쪽 쿼리에는 검색어가 있을 때 `/*+ JOIN_ORDER(j, m) */`를 붙였다가 #610에서 뺐다. 살필 끝과 정렬 인덱스를 정한 뒤로는(#604) 빼도 `job_post`를 먼저 읽는다. 건수 쿼리는 `STRAIGHT_JOIN`이다(ADR-036).

### 응답 시간
아래 목록 값은 #580 전에 쟀다. #580 뒤의 목록 값은 "페이지를 먼저 고르기"에 있다.

1만 건 시드(OPEN 약 6천 건), 쿼리를 12번 돌려 앞의 2번을 빼고 가장 빠른 값이다(ms). 실행마다 새 연결을 열고 결과를 끝까지 읽는다. HTTP는 포함하지 않는다. LIKE는 같은 검색어로 `fulltextPhrase` 없이 만든 S163 이전 문장이다. 로컬 Docker MySQL 8.4에서 세 번 돌렸고 값은 0.3ms 안에서 같았다(2026-12-18).

| searchType | 검색어 | 일치 | 목록 LIKE | 목록 FULLTEXT | 건수 LIKE | 건수 FULLTEXT |
|---|---|---|---:|---:|---:|---:|
| all | 일손 | 흔함 | 0.6 | 57.8 | 5.9 | 18.9 |
| all | 수확 | 흔함 | 0.7 | 17.5 | 6.2 | 4.9 |
| all | 드론방제 | 드묾 | 12.5 | 1.7 | 6.2 | 1.3 |
| content | 일손 | 흔함 | 0.5 | 12.2 | 5.4 | 13.1 |
| content | 수확 | 흔함 | 0.5 | 3.0 | 4.1 | 3.2 |
| content | 드론방제 | 드묾 | 2.3 | 0.9 | 3.4 | 0.6 |
| title | 공고 | 흔함 | 0.5 | 12.2 | 5.2 | 13.1 |
| title | 급구 | 드묾 | 4.2 | 0.5 | 3.1 | 0.3 |

- 1자 검색어 `세`(늘 LIKE): all 목록 0.7·건수 6.2, content 목록 0.5·건수 4.1, title 목록 4.1·건수 3.0.
- 드문 낱말은 FULLTEXT가 빠르다. LIKE는 20건을 채우거나 끝날 때까지 OPEN 공고를 읽지만 FULLTEXT는 일치한 공고만 읽는다.
- 흔한 낱말은 FULLTEXT가 느리다. 목록은 LIKE가 앞쪽 20건에서 멈추는 반면 FULLTEXT는 일치한 공고(최대 약 6천 건)를 모두 읽고 정렬한다. all은 일치한 공고로 파생 테이블을 만든 뒤 정렬해 가장 느리다(57.8ms).

### 다른 쿼리 형태와 10만 건 시드
FULLTEXT를 다르게 쓰는 형태를 같은 방식으로 쟀다(2026-12-18, 로컬 Docker MySQL 8.4, 두 번 측정한 값의 최소). 시드는 위 1만 건과, 같은 SQL의 개수만 10배로 늘린 10만 건(OPEN 6만 건, 회원 5만 명, 낱말 비율 같음)이다. 검색어에 아무 공고에도 없는 `없는말`을 더했다. 모든 형태의 건수와 목록 20건이 LIKE와 같았다.

| 형태 | 내용 | 결과 |
|---|---|---|
| A | S163의 FULLTEXT 쿼리(되돌리기 전) | 아래 표 |
| B | LIKE(S163 이전 쿼리, S165부터 #580 전까지의 쿼리) | 아래 표 |
| C | `MATCH`를 거르는 조건으로만 쓰고 상태 인덱스로 읽기. title·content는 `FORCE INDEX`·`INDEX` 힌트, all은 `MATCH ... OR m.name LIKE` | title·content는 MySQL이 `Can't find FULLTEXT index matching the column list`로 거부했다. all은 상태 인덱스로 읽는다. 10만 건 요청 합계가 일손은 147ms로 B(60ms)보다 느리고, 없는말은 304ms로 B(317ms)와 비슷하다 |
| E | title·content를 `MATCH ... OR j.id = -1`로 써서 상태 인덱스로 읽기 | 10만 건 content 목록 일손 44.5ms(A 132.3, B 0.5), 없는말 37.5ms(A 0.3, B 41.2). 이 두 목록에서는 A와 B의 중간이다 |
| D1 | all 작성자 갈래를 `poster_id IN (SELECT ...)`로 | A와 같다 |
| D2 | all을 `UNION ALL` 뒤 `DISTINCT`로 | 10만 건에서 드문 낱말·없는말은 빠르고(목록 12.8·5.5ms) 흔한 낱말 목록은 588.5ms다 |
| D3 | all 두 갈래에 OPEN·가림·회원 상태 조건을 먼저 적용 | 10만 건 흔한 낱말 목록 572.2ms다 |

요청 하나는 목록과 건수를 함께 실행한다. 아래는 그 합계(ms)다.

| searchType | 검색어 | 1만 건 A | 1만 건 B | 10만 건 A | 10만 건 B |
|---|---|---:|---:|---:|---:|
| all | 일손 | 74.5 | 6.2 | 319.8 | 60.4 |
| all | 수확 | 21.5 | 6.5 | 118.9 | 62.4 |
| all | 드론방제 | 2.6 | 17.9 | 87.6 | 75.2 |
| all | 없는말 | 1.5 | 30.7 | 309.6 | 317.1 |
| content | 일손 | 24.5 | 5.7 | 278.0 | 56.2 |
| content | 수확 | 6.2 | 4.2 | 60.4 | 41.7 |
| content | 드론방제 | 1.3 | 5.5 | 9.1 | 36.3 |
| content | 없는말 | 0.5 | 7.6 | 0.5 | 74.5 |
| title | 공고 | 24.0 | 5.4 | 273.3 | 54.4 |
| title | 급구 | 0.7 | 6.8 | 1.4 | 35.4 |
| title | 없는말 | 0.4 | 6.6 | 0.5 | 71.2 |

- 10만 건에서 A의 all 목록·건수 계획이 바뀌었다. 파생 테이블을 먼저 읽던 것이, `j`를 상태 인덱스로 먼저 읽고 파생 테이블을 `<auto_distinct_key>`로 찾는 순서가 됐다(`j`의 rows 약 4만 8천). `없는말` 목록은 250.6ms로 LIKE(254.1ms)와 비슷하다.
- 작성자 이름 갈래가 `member`를 모두 읽는 것(`w` ALL)은 이 비용의 주된 원인이 아니다. D2도 `member`를 모두 읽지만 파생 테이블을 먼저 읽는 계획이고, 10만 건 `없는말` 건수가 5.4ms다(A 59.0ms).
- 가장 느린 요청: 10만 건에서 LIKE는 all 없는말 317.1ms, title·content 없는말 74.5ms다. FULLTEXT는 all 일손 319.8ms, title·content 흔한 낱말 278.0ms다.

### 결론
ADR-083 "다시 볼 때"(FULLTEXT 갈래가 LIKE보다 나아지지 않음)에 걸린다. FULLTEXT는 드문 낱말과 없는 낱말의 title·content에서만 확실히 빠르다(10만 건 title `급구` 35.4ms → 1.4ms). 기본 searchType인 all은 10만 건에서 없는말만 비슷하고 나머지는 LIKE가 빠르다. 흔한 낱말은 모든 searchType에서 FULLTEXT가 느리다(10만 건에서 모든 공고에 든 낱말은 약 5배, 20%에 든 낱말은 1.4~1.9배). 가장 느린 요청도 LIKE가 같거나 낫다. 다른 쿼리 형태는 한쪽 경우를 빠르게 하면 다른 쪽이 느려졌다. 그래서 검색어를 LIKE로 되돌리고 FULLTEXT 인덱스를 지운다(ADR-083, 구현은 S165, #511). ADR-047 "다시 볼 때"(OPEN 공고 수만 건)는 10만 건 시드(OPEN 6만 건)에서 LIKE 요청이 317ms 이하라 아직 걸리지 않는다.

## 페이지를 먼저 고르기 (#580)
목록은 안쪽 쿼리에서 `job_post`와 `member`만 조인해 조건, 정렬, LIMIT으로 공고 20건을 고른다. 바깥 쿼리가 고른 공고에만 코드 테이블 3개와 통계를 붙이고 같은 정렬을 다시 건다.

전에는 조인 순서가 공고, 코드 3개, 회원이었다. 작성자 이름이 든 검색 조건은 회원을 읽은 뒤에야 판단하므로, 버릴 공고도 코드 테이블을 세 번씩 읽었다. OFFSET으로 건너뛰는 공고도 같았다. 10만 건 `없는말` 검색에서 공고 6만 건을 읽은 시점이 43 ms, 코드 테이블 조인까지 끝난 시점이 240 ms였다(`EXPLAIN ANALYZE`).

| 조건 | 정렬 | 1만 건 전 | 1만 건 후 | 10만 건 전 | 10만 건 후 |
|---|---|---:|---:|---:|---:|
| 없음 | latest | 0.29 | 0.33 | 0.28 | 0.34 |
| 없음, 로그인 | latest | 0.35 | 0.36 | 0.32 | 0.37 |
| 없음 | workDateAsc | 0.24 | 0.30 | 0.25 | 0.29 |
| 없음 | wageDesc | 4.08 | 2.96 | 49.01 | 29.90 |
| 지역 + 기간 | latest | 0.35 | 0.43 | 1.35 | 1.37 |
| 반경 10km | latest | 0.18 | 0.22 | 30.09 | 25.61 |
| 반경 10km | distanceAsc | 0.19 | 0.21 | 0.66 | 0.66 |
| all 일손(모두) | latest | 0.29 | 0.37 | 0.30 | 0.36 |
| all 수확(20%) | latest | 0.46 | 0.42 | 0.47 | 0.40 |
| all 드론방제(0.4%) | latest | 12.03 | 3.14 | 12.32 | 3.40 |
| all 없는말(0건) | latest | 24.90 | 6.12 | 251.80 | 65.91 |
| title 급구(0.2%) | latest | 3.42 | 2.92 | 3.87 | 3.17 |
| title 없는말(0건) | latest | 3.51 | 2.85 | 37.57 | 31.90 |
| content 없는말(0건) | latest | 3.59 | 3.11 | 37.79 | 33.43 |
| poster 없는말(0건) | latest | 23.86 | 5.02 | 243.11 | 53.98 |
| 없음, OFFSET 5000 | latest | 20.21 | 4.17 | 20.27 | 4.66 |
| 없음, OFFSET 5000 | wageDesc | 15.10 | 4.99 | 53.78 | 32.33 |

- 단위는 ms다. 목록 쿼리 하나를 8번 돌려 마지막 7번의 중앙값을 썼다. 시간은 서버가 기록한 문장 시간(`events_statements_history`)이고 건수 쿼리와 HTTP는 포함하지 않는다.
- 환경은 MySQL 8.4.13 컨테이너(버퍼 풀 128 MiB), Apple M4다. 동시 요청은 재지 않았다. 전체를 두 번 쟀고 표는 첫 번째 값이다(2026-12-21).
- 첫 쪽이 바로 차는 검색은 느려졌다. 고른 20건을 기본키로 다시 읽고 정렬하기 때문이다. 두 번의 측정에서 늘어난 값은 가장 클 때 0.11 ms다.
- `title`과 `content`는 조금만 줄었다. 조건이 `job_post`에만 걸려 전에도 버릴 공고는 코드 테이블을 읽지 않았다.
- 정렬과 필터를 바꾼 59개 조건을 두 시드에서 전후 비교했다. 모든 컬럼과 순서가 같았다. 59개 중 47개에 결과가 있었다.
- `JobSearchExplainTest`가 안쪽 쿼리의 테이블이 `j`와 `m`뿐인지, 바깥 `j`가 기본키로 붙는지 단언한다. 정렬, 필터, 쪽마다 한 단계로 정렬한 쿼리와 id 순서가 같은지도 본다.

## 반경 검색 (lat, lng, radiusKm)
기준 위치(37.5, 127.0)와 기본 반경 10km로 `search`(정렬 latest)와 `countSearch`를 EXPLAIN한다(`JobSearchExplainTest`). 시드는 공고의 90%에 PRD 6절 범위 안의 임의 좌표를 넣고 10%는 NULL로 둔다. 조건은 위도·경도 경계 상자(`BETWEEN`)와 `ST_Distance_Sphere`다. 컬럼에 함수를 씌우지 않는다.

| 쿼리 | 기대 인덱스 (ERD `job_post`) | table | type | key | rows | Extra |
|---|---|---|---|---|---|---|
| 목록 `search` | `idx_job_post_status_location (status, latitude, longitude)` | j | range | `idx_job_post_status_location` | 144 | Using index condition; Using where; Using filesort |
| 목록 `search` 정렬 `distanceAsc` | 같음 | j | range | `idx_job_post_status_location` | 144 | Using index condition; Using where; Using filesort |
| 건수 `countSearch` | 같음 | j | range | `idx_job_post_status_location` | 144 | Using index condition; Using where |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |

- 거리순 목록과 건수에는 인덱스 힌트가 있다(위 #615). 이 시드의 반경 10 km에서는 힌트가 없어도 같은 인덱스를 쓴다. 넓은 상자에서도 위치 인덱스를 쓰는지는 `JobSearchExplainTest`가 따로 단언한다.
- 기대와 같다. `j`는 위치 인덱스의 range로 상자 안 후보 약 140행만 읽고 거리와 `blinded_at`은 그 행에서 가린다(건수의 `Using where`).
- 목록의 filesort는 후보 행을 `created_at DESC`(또는 `distance_m`)로 정렬하는 것이다. 후보가 적어 기본 목록의 인덱스 역방향 읽기(위 표)보다 읽는 양이 작다.
- 응답 시간: 1만 건 시드, 쿼리를 12번 돌려 앞의 2번을 빼고 가장 빠른 값이다. 연결 시간과 JDBC 읽기를 포함하고 HTTP는 포함하지 않는다. 로컬 Docker MySQL 8.4 한 번 측정이다. 목록(latest) 3.5ms, 목록(`distanceAsc`) 3.3ms, 건수 3.0ms. `distanceAsc`는 후보 약 140행을 `distance_m`로 정렬(filesort)하며 위치 인덱스 range는 그대로다. rows는 시드를 넣을 때마다 표본이 달라 실행마다 조금 다르다.
