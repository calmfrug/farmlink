# 공고 검색 EXPLAIN

`GET /api/jobs`가 쓰는 쿼리(`JobMapper.xml`의 `search`, `countSearch`)와 기대 인덱스, 1만 건 시드의 EXPLAIN 결과다.

공통 조건: `j.status = 'OPEN'`, 작성자 `m.status = 'ACTIVE'`(`member` 기본키 조인).

## 시드와 확인 방법
- 시드: `backend/src/test/resources/db/perf/job_post_10k.sql`. 공고 10,000건(OPEN 60%, CLOSED 10%, COMPLETED 10%, PENDING 10%, CANCELED 5%, REJECTED 5%), 지역 17개 균등, 구인자 1,000명(공고 10건당 1명), 작업자 4,000명. 넣은 뒤 `ANALYZE TABLE`을 돈다.
- 테스트: `JobSearchExplainTest`. Testcontainers MySQL 8.4의 별도 DB에 Flyway 마이그레이션과 시드를 넣는다. MyBatis가 만든 실제 SQL에 `EXPLAIN`을 붙여 `j`(job_post) 행의 key를 단언한다. 지역+기간 조건은 `regionCode = 47`, `dateFrom = 오늘`, `dateTo = 오늘 + 14일`이다. 정렬은 기본값 `latest`다.
- 테스트는 시드를 넣을 때마다 통계 표본이 달라 rows 값이 조금씩 바뀐다. 아래 rows는 한 번 실행한 값이다.

## 결과

| 쿼리 | 기대 인덱스 (ERD `job_post`) | table | type | key | rows | Extra |
|---|---|---|---|---|---|---|
| 기본 목록 `search` | `idx_job_post_status_created (status, created_at, id)` | j | ref | `idx_job_post_status_created` | 4999 | Using where; Backward index scan |
| | | f | ref | `idx_job_post_file_job_post_id` | 1 | Using index |
| 기본 건수 `countSearch` | 작성자 먼저 읽는 커버링 조인 (ADR-036) | m | index | `idx_member_type_status` | 4785 | Using where; Using index |
| | | j | ref | `idx_job_post_poster_status` | 9 | Using index |
| 지역 + 기간 목록 `search` | `idx_job_post_region_status_first_work_date (region_code, status, first_work_date)` | j | range | `idx_job_post_region_status_first_work_date` | 100 | Using index condition; Using where; Using filesort |
| | | f | ref | `idx_job_post_file_job_post_id` | 1 | Using index |
| 지역 + 기간 건수 `countSearch` | `idx_job_post_region_status_first_work_date` | j | range | `idx_job_post_region_status_first_work_date` | 100 | Using index condition; Using where |

- 기본 목록: 인덱스를 거꾸로 읽어 `created_at DESC, id DESC` 순서를 그대로 얻는다. filesort가 없고 LIMIT 20에서 멈춘다. rows는 옵티마이저 추정값이다.
- 기본 건수: 옵티마이저는 `member`를 `(member_type, status)` 인덱스로 먼저 훑고 구인자마다 `job_post (poster_id, status)` 인덱스만 읽는다. 두 테이블 모두 인덱스만 읽는다(Using index). `(status, first_work_date)`에는 조인에 필요한 `poster_id`가 없어 공고 행을 읽어야 하므로 고르지 않는다. 이 시드 비율(구인자 1,000명, 작업자 4,000명)에서는 그 인덱스에 `poster_id`를 더해 커버링으로 만들어도 계획이 같았다. 지금 인덱스로 PRD 7절을 채우므로 인덱스를 더하지 않았다(ADR-036).
- 기본 건수 계획은 회원 비율에 따라 바뀐다. 작업자가 구인자보다 훨씬 많거나(구인자 1,000명·작업자 50,000명) 구인자가 아주 적으면(구인자 20명·작업자 4,000명) 옵티마이저는 `j`를 `idx_job_post_status_created`로 커버링 없이 읽는다. 그 분포에서는 `(status, first_work_date, poster_id)`처럼 `poster_id`를 붙인 인덱스가 계획을 커버링으로 바꾼다. 위 결과와 `JobSearchExplainTest`의 기본 건수 단언은 이 시드 비율의 계획이다.
- 지역 + 기간: 지역과 상태로 범위를 좁힌 뒤 `first_work_date <= dateTo`를 인덱스 조건으로 거른다. 목록은 남은 약 100행을 정렬한다(filesort).
- 작업자 없이 구인자만 넣으면(회원 테이블이 아주 작으면) 기본 목록도 `member`를 먼저 읽고 `(poster_id, status)`로 조인해 임시 테이블과 filesort를 쓴다. 구인자 수와는 무관했다(구인자 20·100·500·1,000명, 작업자 0명 모두 같은 계획). 작업자를 넣은 분포에서는 기본 목록 key가 `idx_job_post_status_created`였다.

## 그 밖의 메모
- 기간 조건은 컬럼에 함수를 씌우지 않고 `last_work_date >= ?`, `first_work_date <= ?`로 쓴다.
- `thumbnailFileId`는 `job_post_file (job_post_id, id)` 인덱스로 `MIN(id)`를 구한다(위 표의 `f` 행).
- 정렬 `wageDesc`, `workDateAsc`는 전용 인덱스가 없다. 이 기록은 기본 정렬만 확인했다.
