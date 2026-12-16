# 공고 검색 EXPLAIN

`GET /api/jobs`가 쓰는 쿼리(`JobMapper.xml`의 `search`, `countSearch`)와 기대 인덱스, 1만 건 시드의 EXPLAIN 결과다.

공통 조건: `j.status = 'OPEN'`, 작성자 `m.status = 'ACTIVE'`(`member` 기본키 조인).

## 시드와 확인 방법
- 시드: `backend/src/test/resources/db/perf/job_post_10k.sql`. 공고 10,000건(품목 6개·작업 종류 10개 균등, 세부 작업은 3건 중 1건, OPEN 60%, HIDDEN 15%, CLOSED 10%, COMPLETED 10%, CANCELED 5%), 임시로 가려진 공고(`blinded_at`) 0건, 지역 17개 균등, 구인자 1,000명(공고 10건당 1명), 작업자 4,000명. 넣은 뒤 `ANALYZE TABLE`을 돈다.
- 테스트: `JobSearchExplainTest`. Testcontainers MySQL 8.4의 별도 DB에 Flyway 마이그레이션과 시드를 넣는다. MyBatis가 만든 실제 SQL에 `EXPLAIN`을 붙여 `j`(job_post) 행의 key를 단언한다. 기본 건수는 비로그인과 로그인(`viewerId`가 있어 차단 서브쿼리가 붙는다) 두 경우에 `j`의 type·Extra와 `m`(member) 행의 type·key도 단언한다. 지역+기간 조건은 `regionCode = 47`, `dateFrom = 오늘`, `dateTo = 오늘 + 14일`이다. 정렬은 기본값 `latest`다.
- 테스트는 시드를 넣을 때마다 통계 표본이 달라 rows 값이 조금씩 바뀐다. 아래 rows는 한 번 실행한 값이다.
- 아래 rows와 응답 시간은 목록·건수 쿼리에 임시 가림 조건(`j.blinded_at IS NULL`, S124)이 들어간 뒤 다시 잰 값이다(2026-12-15). 시드에 가려진 공고가 없어 조건이 거르는 행은 0건이다.

## 결과

| 쿼리 | 기대 인덱스 (ERD `job_post`) | table | type | key | rows | Extra |
|---|---|---|---|---|---|---|
| 기본 목록 `search` | `idx_job_post_status_created (status, created_at, id)` | j | ref | `idx_job_post_status_created` | 5005 | Using where; Backward index scan |
| | | f | ref | `idx_job_post_file_job_post_id` | 1 | Using index |
| 기본 건수 `countSearch` | `idx_job_post_status_created`, 공고부터 읽고 가려진 공고를 거르는 조인 (ADR-036, S124) | j | ref | `idx_job_post_status_created` | 5005 | Using where |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| 기본 건수(로그인, 차단 서브쿼리 포함) | 같음 | j | ref | `idx_job_post_status_created` | 5005 | Using where |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| | | `<subquery2>` | eq_ref | `<auto_distinct_key>` | 1 | Using where; Not exists |
| | | `<subquery3>` | eq_ref | `<auto_distinct_key>` | 1 | Using where; Not exists |
| | | b | ref | `uk_member_block_active` | 1 | Using where |
| | | b | ref | `idx_member_block_high_released` | 1 | Using index condition |
| 지역 + 기간 목록 `search` | `idx_job_post_region_status_first_work_date (region_code, status, first_work_date)` | j | range | `idx_job_post_region_status_first_work_date` | 100 | Using index condition; Using where; Using filesort |
| | | f | ref | `idx_job_post_file_job_post_id` | 1 | Using index |
| 지역 + 기간 건수 `countSearch` | `idx_job_post_region_status_first_work_date` | j | range | `idx_job_post_region_status_first_work_date` | 100 | Using index condition; Using where |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |

- 기본 목록: 인덱스를 거꾸로 읽어 `created_at DESC, id DESC` 순서를 그대로 얻는다. filesort가 없고 LIMIT 20에서 멈춘다. rows는 옵티마이저 추정값이다.
- 기본 건수: `STRAIGHT_JOIN member`로 `job_post`를 먼저 읽는다. OPEN 공고를 `idx_job_post_status_created`로 읽어 `blinded_at IS NULL`을 행에서 거르고(Using where, 커버링이 아니다) 공고마다 작성자를 기본키로 붙여 `m.status`를 거른다. 읽는 양은 OPEN 공고 수에 묶인다. 조인 순서를 고정했으므로 회원 수는 계획에 들어가지 않는다. 로그인 사용자의 차단 `NOT IN` 서브쿼리는 `j.poster_id`에 걸려 공고를 읽은 뒤 거르는 antijoin(Not exists)으로 붙고 앞의 두 행은 그대로다. `JobSearchExplainTest`가 시드 분포의 비로그인·로그인 건수 계획을 단언한다.
- 조인 순서를 옵티마이저에 맡기면 기본 건수 계획이 회원 수에 따라 바뀌었다. 이 시드에서는 `member`를 `(member_type, status)` 인덱스로 훑고 회원마다 `job_post (poster_id, status)`만 읽었다(회원 수만큼 읽는다). 작업자 50,000명 분포에서는 `j`를 `idx_job_post_status_created`로 커버링 없이 읽었다. 그 사이 분포(회원 1만~2만 명대)에서는 실행마다, 같은 통계에서도 버퍼 풀 상태에 따라 둘 중 하나를 골랐다. 그래서 인덱스와 조인 순서 고정을 함께 넣었다(ADR-036).
- 지역 + 기간: 지역과 상태로 범위를 좁힌 뒤 `first_work_date <= dateTo`를 인덱스 조건으로 거른다. 목록은 남은 약 100행을 정렬한다(filesort).
- 작업자 없이 구인자만 넣으면(회원 테이블이 아주 작으면) 기본 목록도 `member`를 먼저 읽고 `(poster_id, status)`로 조인해 임시 테이블과 filesort를 쓴다. 구인자 수와는 무관했다(구인자 20·100·500·1,000명, 작업자 0명 모두 같은 계획). 작업자를 넣은 분포에서는 기본 목록 key가 `idx_job_post_status_created`였다.

## 그 밖의 메모
- 기간 조건은 컬럼에 함수를 씌우지 않고 `last_work_date >= ?`, `first_work_date <= ?`로 쓴다.
- `thumbnailFileId`는 `job_post_file (job_post_id, id)` 인덱스로 `MIN(id)`를 구한다(위 표의 `f` 행).
- 정렬 `workDateAsc`(`first_work_date ASC, id ASC`) 기본 목록은 `j ref idx_job_post_status_first_work_date [Using where]`로 인덱스 순서대로 읽어 filesort가 없다.
- 정렬 `wageDesc`(`daily_wage DESC, id DESC`)는 전용 인덱스가 없다. 기본 목록은 `j ref idx_job_post_status_created [Using where; Using filesort]`로 OPEN 공고를 모두 읽고 정렬한다.

## 검색어 조건 (keyword, searchType)
앞에 `%`가 붙는 `LIKE`라 인덱스로 범위를 줄이지 못한다(ADR-047). 상태 인덱스로 OPEN 공고를 읽으며 `Using where`로 거른다. 검색어 조건은 `all`이 제목·설명·세부 작업(`work_detail`)·작성자 이름, `content`가 설명 또는 세부 작업을 `LIKE`로 본다(S137, PRD D271). 세부 작업 컬럼에는 인덱스가 없다. `JobSearchExplainTest`가 `keyword=세부`에 searchType 네 가지(all·title·content·poster)의 목록·건수 쿼리를 단언한다. 목록은 `j`의 key가 `idx_job_post_status_created`이고, 건수는 `j`의 key가 `idx_job_post_status_`로 시작하며 `j`나 `m`에 `Using where`가 있다.

| 쿼리 | table | type | key | rows | Extra |
|---|---|---|---|---|---|
| 목록 `search` (all·title·content·poster 공통) | j | ref | `idx_job_post_status_created` | 4859 | Using where; Backward index scan |
| | m | eq_ref | `PRIMARY` | 1 | Using where |
| 건수 `countSearch` all | j | ref | `idx_job_post_status_created` | 4859 | Using where |
| | m | eq_ref | `PRIMARY` | 1 | Using where |
| 건수 `countSearch` title·content | j | ref | `idx_job_post_status_created` | 4859 | Using where |
| | m | eq_ref | `PRIMARY` | 1 | Using where |
| 건수 `countSearch` poster | j | ref | `idx_job_post_status_created` | 4859 | Using where |
| | m | eq_ref | `PRIMARY` | 1 | Using where |

- 건수는 S124부터 검색어가 없어도 `blinded_at`을 행에서 거르므로 커버링 계획(`idx_job_post_status_poster`, Using index)이 없고, 네 searchType 모두 같은 계획이다.
- 목록 쿼리는 검색어가 있을 때만 `/*+ JOIN_ORDER(j, m) */`로 `job_post`를 먼저 읽게 한다. 힌트가 없으면 searchType=poster에서 옵티마이저가 `member`를 전체 훑고(type ALL, rows 4989) 임시 테이블과 filesort를 썼다. 건수 쿼리는 이미 `STRAIGHT_JOIN`이다(ADR-036).
- 응답 시간: 1만 건 시드(OPEN 약 6천 건), `keyword=세부`, 쿼리를 12번 돌려 앞의 2번을 빼고 가장 빠른 값이다. 연결 시간과 JDBC 읽기를 포함하고 HTTP는 포함하지 않는다. 로컬 Docker MySQL 8.4 한 번 측정이다.

| searchType | 목록 (ms) | 건수 (ms) |
|---|---|---|
| all | 8.4 | 9.6 |
| title | 7.6 | 6.4 |
| content | 3.7 | 6.8 |
| poster | 28.5 | 8.4 |

- poster 건수는 가림 조건이 들어가기 전 4.5ms였다. 커버링 계획이 없어지고 `job_post` 행을 읽게 되어 다른 searchType과 비슷한 값이 됐다.

## 반경 검색 (lat, lng, radiusKm)
기준 위치(37.5, 127.0)와 기본 반경 10km로 `search`(정렬 latest)와 `countSearch`를 EXPLAIN한다(`JobSearchExplainTest`). 시드는 공고의 90%에 PRD 6절 범위 안의 임의 좌표를 넣고 10%는 NULL로 둔다. 조건은 위도·경도 경계 상자(`BETWEEN`)와 `ST_Distance_Sphere`다. 컬럼에 함수를 씌우지 않는다.

| 쿼리 | 기대 인덱스 (ERD `job_post`) | table | type | key | rows | Extra |
|---|---|---|---|---|---|---|
| 목록 `search` | `idx_job_post_status_location (status, latitude, longitude)` | j | range | `idx_job_post_status_location` | 144 | Using index condition; Using where; Using filesort |
| 목록 `search` 정렬 `distanceAsc` | 같음 | j | range | `idx_job_post_status_location` | 144 | Using index condition; Using where; Using filesort |
| 건수 `countSearch` | 같음 | j | range | `idx_job_post_status_location` | 144 | Using index condition; Using where |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |

- 기대와 같다. `j`는 위치 인덱스의 range로 상자 안 후보 약 140행만 읽고 거리와 `blinded_at`은 그 행에서 가린다(건수의 `Using where`).
- 목록의 filesort는 후보 행을 `created_at DESC`(또는 `distance_m`)로 정렬하는 것이다. 후보가 적어 기본 목록의 인덱스 역방향 읽기(위 표)보다 읽는 양이 작다.
- 응답 시간: 1만 건 시드, 쿼리를 12번 돌려 앞의 2번을 빼고 가장 빠른 값이다. 연결 시간과 JDBC 읽기를 포함하고 HTTP는 포함하지 않는다. 로컬 Docker MySQL 8.4 한 번 측정이다. 목록(latest) 3.5ms, 목록(`distanceAsc`) 3.3ms, 건수 3.0ms. `distanceAsc`는 후보 약 140행을 `distance_m`로 정렬(filesort)하며 위치 인덱스 range는 그대로다. rows는 시드를 넣을 때마다 표본이 달라 실행마다 조금 다르다.
