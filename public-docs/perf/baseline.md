# 성능 기준값

목록 쿼리와 일 배치의 읽은 행 수를 85만 행 규모의 시드에서 잰 기준값이다. 이후 쿼리와 인덱스를 바꿀 때 이 값과 비교한다.

## 조건
- 커밋 `8f9559b`, MySQL 8.4.13(`mysql:8.4`, 버퍼 풀 128 MiB), macOS arm64 10코어, 같은 기계에서 Gradle 테스트 JVM이 함께 돌았다.
- 실행: `scripts/perf-baseline.sh`(인자 없음). 컨테이너는 끝나면 지운다. 두 번 돌려 Handler_read 합은 같았고(반경 검색만 시드의 `RAND()` 좌표 때문에 다르다) 버퍼 풀 읽기는 최대 3% 달랐다(반경 검색 제외).
- 시드: `backend/src/test/resources/db/perf/job_post_10k.sql` 뒤에 `baseline_850k.sql`. 회원 50,000명, 공고 26,000건(OPEN 6,000건), 지원 200,000건, 근무 131,000건, 정산 103,000건, 평가 100,000건, 알림 500,000건, 구직 글 20,000건, 일 제안 50,000건. 차단 행은 없다.
- 지표: EXPLAIN, `Handler_read%` 합(`SELECT 1` 기준값을 뺀 값), 버퍼 풀 논리 읽기(`Innodb_buffer_pool_read_requests` 차이). 시간은 7번의 중앙값이고 참고값이다. 판단은 읽은 행 수와 실행 계획으로 한다.
- 시간과 버퍼 풀 읽기는 실행마다 조금 다르다. 아래 값은 두 번째 실행이다.

## 목록 쿼리
`rows`는 옵티마이저 추정값이고, `Handler_read`는 실제로 읽은 값이다.

| 쿼리 | 계획 (table type key rows) | Handler_read | 버퍼 풀 읽기 | 시간 (ms) | 결과 행 |
|---|---|---|---|---|---|
| 공고 목록, 기본 | j ref `idx_job_post_status_created` 6000 (Backward index scan) | 1,945 | 3,409 | 1.3 | 20 |
| 공고 건수, 기본 | j ref `idx_job_post_status_first_work_date` 6000 → m eq_ref PRIMARY | 12,002 | 30,217 | 5.6 | 1 |
| 공고 건수, 로그인(차단 서브쿼리) | 위와 같고 차단 서브쿼리 antijoin | 24,004 | 30,225 | 6.2 | 1 |
| 공고 목록, 지역 + 기간 | j range `idx_job_post_region_status_first_work_date` 100 (Using filesort) | 2,087 | 3,686 | 1.6 | 20 |
| 공고 건수, 지역 + 기간 | 같은 인덱스 range 100 → m eq_ref | 202 | 599 | 0.3 | 1 |
| 구직 글 목록(로그인) | p ref `idx_seeker_post_status_created` 9997 (Using temporary; Using filesort) | 313,343 | 653,520 | 228 | 20 |
| 구직 글 건수(로그인) | p ref `idx_seeker_post_status_created` 9997 → m eq_ref | 36,005 | 90,359 | 14.7 | 1 |
| 지원자 목록, 지원 10건 공고 `appliedAt` | a ref `idx_job_application_job_post` 10 | 178 | 616 | 0.7~1.2 | 10 |
| 지원자 목록, 같은 공고 `reliability` | 위와 같고 Using temporary; Using filesort | 178 | 616 | 0.7 | 10 |
| 받은 제안 목록, 제안 3건 작업자 | o ref `idx_job_offer_worker` 3 (Using temporary; Using filesort) | 426 | 935 | 0.8 | 3 |

- 구직 글 목록이 가장 크다. 정렬이 임시 테이블을 거쳐 `LIMIT 20` 전에 후보 약 9,000행을 모두 읽고, 행마다 작성자 통계 서브쿼리(평점, 완료 수, 노쇼 수)가 돈다고 읽는다(읽은 행 수에서 한 추론). 같은 통계 서브쿼리가 공고 목록(작성자 통계), 지원자 목록, 받은 제안 목록에도 붙는다. 공고 목록은 20행만 읽어 서브쿼리도 20번이다.
- 지원자 목록과 받은 제안 목록은 시드에서 가장 많은 한 건(지원 10건, 제안 3건)이라 작다. 지원이 많은 공고에서의 값은 재지 않았다.
- 이 표는 첫 페이지만 쟀다. 뒤쪽 페이지는 재지 않았다.

## 후보 조건 확인

### 출근 예정 알림 대상 조회 (`findAttendanceNoticeTargets`)
| table | type | key | rows | Extra |
|---|---|---|---|---|
| j | ALL | | 24570 | Using where; Using temporary; Using filesort |
| a | ref | `idx_job_application_post_applicant_status` | 7 | Using where; Using index |
| s | ref | `idx_work_schedule_application_date` | 1 | Using where; FirstMatch(a) |
| `<subquery3>` | eq_ref | `<auto_distinct_key>` | 1 | Using where; Not exists |
| n | ALL | | 497214 | Using where |

Handler_read 554,007, 버퍼 풀 읽기 55,668, 55 ms, 결과 4,000행. `notification`을 전체 읽는다(인덱스가 `(member_id, ...)`뿐이다). 일 배치(약 50초)의 0.1%다.

### 일별 통계 집계 (`upsertDaily`, 지역 17곳)
| table | type | key | rows | Extra |
|---|---|---|---|---|
| ja | ALL | | 200688 | Using where; Using temporary |
| jp | eq_ref | PRIMARY | 1 | |
| j | range | `idx_job_post_status_first_work_date` | 3 | Using index condition; Using temporary |
| st | range | `idx_settlement_created_at` | 1 | Using index condition; Using temporary |

Handler_read 202,759, 버퍼 풀 읽기 4,073, 19.5 ms. `applied_at` 범위 조건에 쓸 인덱스가 없어 `job_application`을 전체 읽는다. 일 배치의 0.04%다.

### 반경 검색 (37.5, 127.0 / 10 km)
| 쿼리 | table | type | key | rows | Extra | Handler_read |
|---|---|---|---|---|---|---|
| 목록 | j | range | `idx_job_post_status_location` | 155 | Using index condition; Using where; Using filesort | 410 |
| 건수 | j | range | `idx_job_post_status_location` | 155 | Using index condition; Using where | 10 |

Handler_read는 시드의 임의 좌표 때문에 실행마다 다르다(목록 196~410, 건수 6~10).

### 검색어 검색 (`keyword=세부`)
| searchType | 목록 Handler_read | 목록 결과 행 | 건수 Handler_read |
|---|---|---|---|
| all | 2,166 | 20 | 12,002 |
| title | 6,002 | 0 | 6,002 |
| content | 1,996 | 20 | 8,001 |
| poster | 30,002 | 0 | 12,002 |

목록 계획은 네 가지 모두 j ref `idx_job_post_status_created` 6000 → m eq_ref PRIMARY이고, 건수 계획은 j ref `idx_job_post_status_first_work_date` 6000 → m eq_ref PRIMARY이다. 결과가 20행을 채우지 못하면(title, poster는 0행) 목록도 OPEN 공고 6,000건을 모두 읽는다. poster 목록은 작성자 이름 조건 때문에 30,002를 읽는다.

## 일 배치 (실제 일일 Job 한 번, 기준일 어제)
| step | 읽기 | 쓰기 | 커밋 | 시간 (ms) |
|---|---|---|---|---|
| CLOSE_RECRUITING | 0 | 0 | 1 | 70 |
| EXPIRE_APPLICATIONS | 8,809 | 8,809 | 1 | 8,062 |
| AUTO_ATTENDANCE | 0 | 0 | 0 | 50 |
| ATTENDANCE_NOTICE | 4,000 | 4,000 | 1 | 748 |
| COMPLETE_POSTS | 1,000 | 1,000 | 1 | 1,003 |
| GRADE | 50,000 | 50,000 | 500 | 39,994 |
| STATS | 17 | 17 | 1 | 29 |
| RESTORE_BLINDED | 0 | 0 | 1 | 12 |

첫 번째 실행의 GRADE는 41,358 ms다.

### GRADE step의 쿼리 수
서버가 실행한 문장의 digest 실행 횟수를 GRADE 읽기 수 50,000으로 나눈 값이다.

| 문장 | 실행 횟수 | 회원당 | 읽은 행(examined) | 시간 합 (ms) |
|---|---|---|---|---|
| `SELECT ... FROM member WHERE id = ? FOR UPDATE`(`lockForUpdate`) | 50,000 | 1.00 | 50,000 | 904 |
| 회원 조회(`getMe`) | 50,000 | 1.00 | | 1,612 |
| `findStats`(서브쿼리 7개) | 50,000 | 1.00 | 452,019 | 9,735 |
| `findPoliciesHighestFirst` | 10,508 | 0.21 | 84,064 | 267 |
| `UPDATE member SET grade_code` | 10,169 | 0.20 | 10,169 | 576 |
| `INSERT INTO grade_history` | 10,169 | 0.20 | | 424 |
| `INSERT INTO notification`(등급 변경 알림, 아래 합계에서 뺀 값) | 10,169 | 0.20 | | |

- 회원당 쿼리는 3.82개다(조회 3.21, 쓰기 0.61). 등급이 바뀐 회원은 50,000명 중 10,169명(20.3%)이다. 모든 회원이 SPROUT에서 시작했다.
- 정책 조회가 회원 수보다 적은 것은 MyBatis 로컬 캐시 때문이다. 같은 트랜잭션(chunk 100명) 안에서는 INSERT나 UPDATE가 있기 전까지 같은 문장이 캐시에서 나온다.
- chunk마다 대상 회원 조회 1번(501번)과 COMMIT이 있다.
- 알림 INSERT 22,978건은 만료 8,809, 출근 예정 4,000, 등급 변경 10,169를 합한 값이다.
- `findStats`의 읽은 행은 두 번의 실행에서 452,019와 613,210이었다(계획이 실행마다 조금 다르다). 문장 실행 횟수는 같았다.
- `SELECT @@SESSION.transaction_read_only`가 53,128번 보이지만 JDBC 드라이버가 보내는 문장이라 세지 않았다.
