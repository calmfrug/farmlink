# 공고 검색 EXPLAIN

`GET /api/jobs`가 쓰는 쿼리(`JobMapper.xml`의 `search`, `countSearch`)와 기대 인덱스, 1만 건 시드의 EXPLAIN 결과다.

공통 조건: `j.status = 'OPEN'`, 작성자 `m.status = 'ACTIVE'`(`member` 기본키 조인).

## 시드와 확인 방법
- 시드: `backend/src/test/resources/db/perf/job_post_10k.sql`. 공고 10,000건(OPEN 60%, CLOSED 10%, COMPLETED 10%, PENDING 10%, CANCELED 5%, REJECTED 5%), 지역 17개 균등, 구인자 1,000명(공고 10건당 1명), 작업자 4,000명. 넣은 뒤 `ANALYZE TABLE`을 돈다.
- 테스트: `JobSearchExplainTest`. Testcontainers MySQL 8.4의 별도 DB에 Flyway 마이그레이션과 시드를 넣는다. MyBatis가 만든 실제 SQL에 `EXPLAIN`을 붙여 `j`(job_post) 행의 key를 단언한다. 기본 건수는 비로그인과 로그인(`viewerId`가 있어 차단 서브쿼리가 붙는다) 두 경우에 `j`의 type·Extra와 `m`(member) 행의 type·key도 단언한다. 지역+기간 조건은 `regionCode = 47`, `dateFrom = 오늘`, `dateTo = 오늘 + 14일`이다. 정렬은 기본값 `latest`다.
- 테스트는 시드를 넣을 때마다 통계 표본이 달라 rows 값이 조금씩 바뀐다. 아래 rows는 한 번 실행한 값이다.

## 결과

| 쿼리 | 기대 인덱스 (ERD `job_post`) | table | type | key | rows | Extra |
|---|---|---|---|---|---|---|
| 기본 목록 `search` | `idx_job_post_status_created (status, created_at, id)` | j | ref | `idx_job_post_status_created` | 4999 | Using where; Backward index scan |
| | | f | ref | `idx_job_post_file_job_post_id` | 1 | Using index |
| 기본 건수 `countSearch` | `idx_job_post_status_poster (status, poster_id)`, 공고부터 읽는 커버링 조인 (ADR-036) | j | ref | `idx_job_post_status_poster` | 4996 | Using index |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| 기본 건수(로그인, 차단 서브쿼리 포함) | 같음 | j | ref | `idx_job_post_status_poster` | 4996 | Using index |
| | | m | eq_ref | `PRIMARY` | 1 | Using where |
| | | `<subquery2>` | eq_ref | `<auto_distinct_key>` | 1 | Using where; Not exists |
| | | `<subquery3>` | eq_ref | `<auto_distinct_key>` | 1 | Using where; Not exists |
| | | b | ref | `uk_member_block_active` | 1 | Using where |
| | | b | ref | `idx_member_block_high_released` | 1 | Using index condition |
| 지역 + 기간 목록 `search` | `idx_job_post_region_status_first_work_date (region_code, status, first_work_date)` | j | range | `idx_job_post_region_status_first_work_date` | 100 | Using index condition; Using where; Using filesort |
| | | f | ref | `idx_job_post_file_job_post_id` | 1 | Using index |
| 지역 + 기간 건수 `countSearch` | `idx_job_post_region_status_first_work_date` | j | range | `idx_job_post_region_status_first_work_date` | 100 | Using index condition; Using where |

- 기본 목록: 인덱스를 거꾸로 읽어 `created_at DESC, id DESC` 순서를 그대로 얻는다. filesort가 없고 LIMIT 20에서 멈춘다. rows는 옵티마이저 추정값이다.
- 기본 건수: `STRAIGHT_JOIN member`로 `job_post`를 먼저 읽는다. OPEN 공고를 `(status, poster_id)` 인덱스만으로 읽고(Using index) 공고마다 작성자를 기본키로 붙여 `m.status`를 거른다. 읽는 양은 OPEN 공고 수에 묶인다. 조인 순서를 고정했으므로 회원 수는 계획에 들어가지 않는다. 로그인 사용자의 차단 `NOT IN` 서브쿼리는 `j.poster_id`에 걸려 공고를 읽은 뒤 거르는 antijoin(Not exists)으로 붙고 앞의 두 행은 그대로다. `JobSearchExplainTest`가 시드 분포의 비로그인·로그인 건수 계획을 단언한다.
- 조인 순서를 옵티마이저에 맡기면 기본 건수 계획이 회원 수에 따라 바뀌었다. 이 시드에서는 `member`를 `(member_type, status)` 인덱스로 훑고 회원마다 `job_post (poster_id, status)`만 읽었다(회원 수만큼 읽는다). 작업자 50,000명 분포에서는 `j`를 `idx_job_post_status_created`로 커버링 없이 읽었다. 그 사이 분포(회원 1만~2만 명대)에서는 실행마다, 같은 통계에서도 버퍼 풀 상태에 따라 둘 중 하나를 골랐다. 그래서 인덱스와 조인 순서 고정을 함께 넣었다(ADR-036).
- 지역 + 기간: 지역과 상태로 범위를 좁힌 뒤 `first_work_date <= dateTo`를 인덱스 조건으로 거른다. 목록은 남은 약 100행을 정렬한다(filesort).
- 작업자 없이 구인자만 넣으면(회원 테이블이 아주 작으면) 기본 목록도 `member`를 먼저 읽고 `(poster_id, status)`로 조인해 임시 테이블과 filesort를 쓴다. 구인자 수와는 무관했다(구인자 20·100·500·1,000명, 작업자 0명 모두 같은 계획). 작업자를 넣은 분포에서는 기본 목록 key가 `idx_job_post_status_created`였다.

## 그 밖의 메모
- 기간 조건은 컬럼에 함수를 씌우지 않고 `last_work_date >= ?`, `first_work_date <= ?`로 쓴다.
- `thumbnailFileId`는 `job_post_file (job_post_id, id)` 인덱스로 `MIN(id)`를 구한다(위 표의 `f` 행).
- 정렬 `workDateAsc`(`first_work_date ASC, id ASC`) 기본 목록은 `j ref idx_job_post_status_first_work_date [Using where]`로 인덱스 순서대로 읽어 filesort가 없다.
- 정렬 `wageDesc`(`daily_wage DESC, id DESC`)는 전용 인덱스가 없다. 기본 목록은 `j ref idx_job_post_status_created [Using where; Using filesort]`로 OPEN 공고를 모두 읽고 정렬한다.
