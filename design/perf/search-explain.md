# 공고 검색 EXPLAIN

`GET /api/jobs`가 쓰는 쿼리(`JobMapper.xml`의 `search`, `countSearch`)와 기대 인덱스다. 1만 건 시드의 EXPLAIN 결과는 S54가 채운다.

공통 조건: `j.status = 'OPEN'`, 작성자 `m.status = 'ACTIVE'`(`member` 기본키 조인).

| 쿼리 | 조건 | 정렬 | 기대 인덱스 (ERD `job_post`) | EXPLAIN 결과 |
|---|---|---|---|---|
| 기본 목록 `search` | OPEN | `created_at DESC, id DESC` | `idx_job_post_status_created (status, created_at, id)` | S54 |
| 기본 건수 `countSearch` | OPEN | 없음 | `idx_job_post_status_created`. 작성자 조인에 `poster_id`가 필요하고 인덱스에 없어 커버링이 아니다. 판단은 S54 EXPLAIN | S54 |
| 지역 + 기간 목록 `search` | OPEN, `region_code = ?`, `last_work_date >= dateFrom`, `first_work_date <= dateTo` | `created_at DESC, id DESC` | `idx_job_post_region_status_first_work_date (region_code, status, first_work_date)` | S54 |
| 지역 + 기간 건수 `countSearch` | 위와 같음 | 없음 | `idx_job_post_region_status_first_work_date` | S54 |

- 기간 조건은 컬럼에 함수를 씌우지 않고 `last_work_date >= ?`, `first_work_date <= ?`로 쓴다.
- `thumbnailFileId`는 `job_post_file (job_post_id, id)` 인덱스로 `MIN(id)`를 구한다.
- 정렬 `wageDesc`, `workDateAsc`는 전용 인덱스가 없다. S54 결과를 보고 판단한다.
