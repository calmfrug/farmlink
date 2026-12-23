# 성능 기준값

목록 쿼리와 일 배치의 읽은 행 수를 회원 5만 명 규모의 시드에서 잰 기준값이다. 이후 쿼리와 인덱스를 바꿀 때 이 값과 비교한다.

## 조건
- 커밋 `4d14b99`에 측정 테스트 위치와 실행 명령만 바꾼 작업 트리 변경이 있는 상태에서 쟀다. MySQL 8.4.13(`mysql:8.4`, 버퍼 풀 128 MiB), macOS arm64 10코어. 같은 기계에서 Gradle 테스트 JVM이 함께 돌았다.
- 실행: `scripts/perf-baseline.sh`(인자 없음)를 한 번 돌린 값이다. 컨테이너는 끝나면 지운다. 반복 실행 사이의 차이는 이 문서의 값으로는 재지 않았다.
- 시드: `backend/src/test/resources/db/perf/job_post_10k.sql` 뒤에 `member_50k.sql`. 회원 50,000명, 공고 26,000건(OPEN 6,000건), 지원 200,000건, 근무 131,000건, 정산 103,000건, 평가 100,000건, 알림 500,000건, 구직 글 20,000건(OPEN 18,000건), 일 제안 50,000건. 차단 행은 없다. 추가한 공고 16,000건은 좌표가 비어 있다.
- 시드 변경(#514): 이 값을 잰 뒤 NO_SHOW 지원 14,000건의 `finished_at`을 채웠다. 비어 있으면 지원자 목록 API가 500을 돌려준다. 2026-12-18에 같은 코드로 변경 전후 시드를 한 번씩 쟀다. 이 문서의 쿼리는 반경 검색을 빼고 Handler_read가 모두 같고 일 배치의 만료·출근 예정·공고 완료·등급 대상 건수도 같다. 반경 검색은 좌표가 실행마다 달라 비교하지 않는다. 그래서 이 문서의 값은 새 시드의 값과 비교할 수 있다.
- 시드 변경(#520): 날짜별 수락 인원(`job_post_date.accepted_count`)에 NO_SHOW 지원 14,000건을 더했다. 마이그레이션과 시연 시드는 이미 세고 있었다. 2026-12-19에 같은 코드로 변경 전후 시드를 한 번씩 쟀다. 이 문서의 쿼리는 반경 검색을 빼고 Handler_read가 모두 같다. 일 배치의 만료(8,764건)·출근 예정·공고 완료·등급 대상 건수도 같다. 몇 쿼리는 추정 rows, 서브쿼리가 고른 인덱스, 받은 제안 목록의 조인 순서(`member`와 `job_post_date`)가 달랐지만 읽은 행 수는 같다. 그래서 시드 변경은 이 문서의 값과 비교하는 데 영향을 주지 않는다. 그동안 코드가 바뀐 항목의 차이는 각 문서를 본다.
- 지표: EXPLAIN, `Handler_read%` 합(`SELECT 1` 기준값을 뺀 값), 버퍼 풀 논리 읽기(`Innodb_buffer_pool_read_requests` 차이). 시간은 7번의 중앙값이고 참고값이다. 판단은 읽은 행 수와 실행 계획으로 한다.
- EXPLAIN의 `rows`는 옵티마이저 추정값이다. 실제로 읽은 행 수는 Handler_read 합이다.

## 목록 쿼리
| 쿼리 | 계획 (table type key 추정 rows) | Handler_read | 버퍼 풀 읽기 | 시간 (ms) | 결과 행 |
|---|---|---|---|---|---|
| 공고 목록, 기본 | j ref `idx_job_post_status_created` 6000 (Backward index scan) | 1,945 | 3,339 | 1.4 | 20 |
| 공고 건수, 기본 | j ref `idx_job_post_status_first_work_date` 6000 → m eq_ref PRIMARY | 12,002 | 30,221 | 5.5 | 1 |
| 공고 건수, 로그인(차단 서브쿼리) | 위와 같고 차단 서브쿼리 antijoin | 24,004 | 30,225 | 5.9 | 1 |
| 공고 목록, 지역 + 기간 | j range `idx_job_post_region_status_first_work_date` 100 (Using filesort) | 2,087 | 3,614 | 1.2 | 20 |
| 공고 건수, 지역 + 기간 | 같은 인덱스 range 100 → m eq_ref | 202 | 599 | 0.3 | 1 |
| 구직 글 목록(로그인) | p ref `idx_seeker_post_status_created` 9997 (Using temporary; Using filesort) → m eq_ref → b ALL(hash antijoin) | 313,343 | 654,738 | 206.8 | 20 |
| 구직 글 건수(로그인) | p ref `idx_seeker_post_status_created` 9997 → m eq_ref → b ALL(hash antijoin) | 36,005 | 90,359 | 14.8 | 1 |
| 지원자 목록, 지원 10건 공고 `appliedAt` | j const PRIMARY (Using filesort) → a ref `idx_job_application_job_post` 10 | 178 | 616 | 1.2 | 10 |
| 지원자 목록, 같은 공고 `reliability` | j const PRIMARY (Using temporary; Using filesort) → a ref `idx_job_application_job_post` 10 | 178 | 616 | 0.7 | 10 |
| 받은 제안 목록, 제안 3건 작업자 | o ref `idx_job_offer_worker` 3 (Using temporary; Using filesort) | 426 | 923 | 0.7 | 3 |

- 구직 글 목록이 가장 크다. 계획에 `Using temporary; Using filesort`가 있고 Handler_read가 313,343이다. 건수 쿼리는 같은 후보를 읽어 36,005이고, 시드의 OPEN 구직 글은 18,000건이다(추정 rows 9,997은 실제와 다르다). 정렬이 `LIMIT 20` 전에 후보를 모두 읽고 행마다 작성자 통계 서브쿼리가 도는 것으로 읽힌다(Handler_read에서 한 추론이고 서브쿼리 실행 횟수는 재지 않았다).
- 구직 글 목록은 #433에서 고쳤다. 원인과 전후 값은 [구직 글 목록의 실행 계획](seeker-list.md)에 있다. 이 표는 고치기 전 값이다.
- 공고 기본 건수는 #581에서 인덱스만 읽게 고쳤다. 전후 값은 [공고 검색 EXPLAIN](search-explain.md)의 "기본 건수의 인덱스"에 있다. 이 표는 고치기 전 값이다.
- 공고 목록은 20행만 읽어 1,945이다.
- 지원자 목록과 받은 제안 목록은 시드에서 가장 많은 한 건(지원 10건, 제안 3건)이라 작다. 지원자 25명과 204명인 공고는 #605에서 쟀다. 값은 [구직 글 목록의 실행 계획](seeker-list.md)의 "리뷰가 몰린 회원"에 있다. 큰 제안 목록은 재지 않았다.
- 이 표는 첫 페이지만 쟀다. 뒤쪽 페이지는 재지 않았다.

## 후보 조건 확인

출근 예정 알림은 #435에서 인덱스를 더했다가 #530에서 지우고 [묶어 넣기](attendance-notice.md)로 바꿨다. 일별 통계는 인덱스를 재 보고 더하지 않았다. 값과 이유는 [일 배치 조회용 인덱스](batch-indexes.md)에 있다. 아래는 #435 전에 잰 값이다.

### 출근 예정 알림 대상 조회 (`findAttendanceNoticeTargets`)
| table | type | key | 추정 rows | Extra |
|---|---|---|---|---|
| j | ALL | | 25893 | Using where; Using temporary; Using filesort |
| a | ref | `idx_job_application_post_applicant_status` | 7 | Using where; Using index |
| s | ref | `idx_work_schedule_application_date` | 1 | Using where; FirstMatch(a) |
| `<subquery3>` | eq_ref | `<auto_distinct_key>` | 1 | Using where; Not exists |
| n | ALL | | 496900 | Using where |

Handler_read 554,007, 버퍼 풀 읽기 55,668, 55.9 ms, 결과 4,000행. `notification`(500,000행)과 `job_post`(26,000행)를 인덱스 없이 읽는다. ATTENDANCE_NOTICE step(725 ms)의 7.7%이고, 일 Job 전체(52,370 ms)의 0.1%다. 절대 비용은 쿼리 한 번에 약 56 ms다.

### 일별 통계 집계 (`upsertDaily`, 지역 17곳)
| table | type | key | 추정 rows | Extra |
|---|---|---|---|---|
| ja | ALL | | 196956 | Using where; Using temporary |
| j | range | `idx_job_post_status_first_work_date` | 3 | Using index condition; Using temporary |
| st | range | `idx_settlement_created_at` | 1 | Using index condition; Using temporary |

(파생 테이블 행은 생략했다. 전체는 `raw/results.txt`.) Handler_read 202,759, 버퍼 풀 읽기 4,075, 22.2 ms, 결과 17행. `job_application`(200,000행)을 인덱스 없이 읽는다. STATS step(28 ms)의 79%이고 일 Job 전체의 0.04%다. 절대 비용은 쿼리 한 번에 약 22 ms다.

### 반경 검색 (37.5, 127.0 / 10 km)
| 쿼리 | table | type | key | 추정 rows | Extra | Handler_read | 결과 행 |
|---|---|---|---|---|---|---|---|
| 목록 | j | range | `idx_job_post_status_location` | 164 | Using index condition; Using where; Using filesort | 401 | 4 |
| 건수 | j | range | `idx_job_post_status_location` | 164 | Using index condition; Using where | 10 | 1 |

경계 상자 인덱스(`idx_job_post_status_location`)를 쓴다. 시드의 추가 공고 16,000건은 좌표가 비어 있어 위치 인덱스가 담은 OPEN 공고는 1만 건 시드와 같다. 그래서 이 값은 "공고 수만 건에서 반경 검색"을 보이지 못한다. 좌표는 시드가 `RAND()`로 만들어 실행마다 달라진다.

### 검색어 검색 (`keyword=세부`)
| searchType | 목록 Handler_read | 목록 결과 행 | 건수 Handler_read |
|---|---|---|---|
| all | 2,166 | 20 | 12,002 |
| title | 6,002 | 0 | 6,002 |
| content | 1,996 | 20 | 8,001 |
| poster | 30,002 | 0 | 12,002 |

목록 계획은 네 가지 모두 j ref `idx_job_post_status_created` 6000 → m eq_ref PRIMARY이고, 건수 계획은 j ref `idx_job_post_status_first_work_date` 6000 → m eq_ref PRIMARY이다. 결과가 20행을 채우지 못하면(title, poster는 0행) 목록도 OPEN 공고 6,000건을 모두 읽는다. poster 목록은 작성자 조건 때문에 30,002를 읽는다.

## 일 배치 (실제 일일 Job 한 번, 기준일 어제)
| step | 읽기 | 쓰기 | 커밋 | 시간 (ms) |
|---|---|---|---|---|
| CLOSE_RECRUITING | 0 | 0 | 1 | 63 |
| EXPIRE_APPLICATIONS | 8,807 | 8,807 | 1 | 7,070 |
| AUTO_ATTENDANCE | 0 | 0 | 0 | 42 |
| ATTENDANCE_NOTICE | 4,000 | 4,000 | 1 | 725 |
| COMPLETE_POSTS | 1,000 | 1,000 | 1 | 957 |
| GRADE | 50,000 | 50,000 | 500 | 43,475 |
| STATS | 17 | 17 | 1 | 28 |
| RESTORE_BLINDED | 0 | 0 | 1 | 10 |

EXPIRE_APPLICATIONS의 건수는 실행 날짜에 따라 달라진다(시드의 날짜가 `CURDATE()` 기준이다).

### GRADE step의 쿼리 수
서버가 실행한 문장의 digest 실행 횟수를 GRADE 읽기 수 50,000으로 나눈 값이다. 이 표는 문장을 묶기 전에 잰 값이다. 지금은 평소에 바뀐 회원만 읽는다. 그 값과 묶은 뒤의 값은 [등급 배치의 쿼리 수와 대상 수](grade-batch.md)와 [등급 변경과 알림의 묶음 쓰기](bulk-notification-writes.md)에 있다.

| 문장 | 실행 횟수 | 회원당 | 읽은 행(examined) | 시간 합 (ms) |
|---|---|---|---|---|
| `SELECT ... FROM member WHERE id = ? FOR UPDATE`(`lockForUpdate`) | 50,000 | 1.00 | 50,000 | 924 |
| 회원 조회(`getMe`) | 50,000 | 1.00 | 50,000 | 1,553 |
| `findStats`(서브쿼리 7개) | 50,000 | 1.00 | 613,210 | 9,269 |
| `findPoliciesHighestFirst` | 10,508 | 0.21 | 84,064 | 246 |
| `UPDATE member SET grade_code` | 10,169 | 0.20 | 10,169 | 493 |
| `INSERT INTO grade_history` | 10,169 | 0.20 | 0 | 421 |
| `INSERT INTO notification`(등급 변경 알림) | 10,169 | 0.20 | | |

- 회원당 쿼리는 3.82개다(조회 3.21, 쓰기 0.61). 등급이 바뀐 회원은 50,000명 중 10,169명(20.3%)이다. 모든 회원이 SPROUT에서 시작했다.
- 알림 INSERT 문장 22,976건은 만료 8,807, 출근 예정 4,000, 등급 변경의 합이다. 등급 변경 10,169건은 이 합에서 뺀 값이고 따로 센 값이 아니다.
- 정책 조회가 회원 수보다 적은 것은 MyBatis 로컬 캐시 때문이다. 같은 트랜잭션(chunk 100명) 안에서는 INSERT나 UPDATE가 있기 전까지 같은 문장이 캐시에서 나온다.
- chunk마다 대상 회원 조회 1번이 있다(문장 실행 501번, examined 50,000).
- `findStats`는 읽은 행(examined)과 실행 횟수만 digest에 있다. 계획(EXPLAIN)은 이 실행에서 따로 잡지 않았다.
- `SELECT @@SESSION.transaction_read_only`가 53,124번 보이지만 JDBC 드라이버가 보내는 문장이라 세지 않았다.

## 다시 잰 값과 버퍼 풀을 비운 읽기 (#610)
위의 표는 2026-12-16 코드의 값이다. #603에서 측정 테스트가 부르던 메서드가 없어져 돌지 않던 것을 고치고 커밋 `1121f287`에서 다시 쟀다(2026-12-23). 비교할 때는 이 표를 쓴다.

- 시드에 `grade_penalty.sql`(처리된 분쟁 3,000건, 구인자 지각 취소)과 `hot_member.sql`(평가가 몰린 회원 두 명)을 더했다. `baseline_850k.sql`은 `member_50k.sql`로 이름만 바꿨다.
- "데운 값"은 같은 쿼리를 되풀이한 중앙값이다. 앞의 측정과 같은 방법이다.
- "비운 뒤"는 버퍼 풀을 비우고 한 번 실행한 값이다. 버퍼 풀을 8 MB로 줄이고 알림 50만 건을 읽어 남은 페이지를 밀어낸 뒤 128 MB로 되돌렸다. 한 번 잰 값이라 참고로만 쓴다.
- 시드는 약 350 MB라 버퍼 풀 128 MB보다 크다. 쿼리 하나가 읽는 페이지는 버퍼 풀에 다 들어간다.

| 쿼리 | Handler_read | 데운 값 (ms) | 비운 뒤 (ms) | 디스크에서 읽은 페이지 |
|---|---|---|---|---|
| 공고 목록, 기본 | 2,006 | 1.3 | 5.5 | 194 |
| 공고 건수, 기본 | 2,102 | 0.5 | 1.1 | 29 |
| 공고 건수, 로그인 | 2,304 | 0.8 | 1.1 | 33 |
| 공고 목록, 지역 + 기간 | 2,118 | 1.4 | 5.4 | 491 |
| 공고 건수, 지역 + 기간 | 303 | 0.6 | 3.0 | 193 |
| 구직 글 목록(로그인) | 460 | 1.7 | 2.9 | 270 |
| 지원자 목록 `appliedAt` | 178 | 0.7 | 3.1 | 264 |
| 받은 제안 목록 | 396 | 1.1 | 3.5 | 393 |
| 출근 예정 알림 대상 | 51,524 | 38.9 | 43.4 | 432 |
| 일별 통계 집계 | 202,865 | 19.6 | 30.2 | 1,213 |
| 반경 10 km 목록 | 102 | 0.8 | 1.8 | 166 |
| 검색어 목록, all | 2,098 | 1.5 | 3.3 | 142 |
| 검색어 건수, all | 7,004 | 4.0 | 5.2 | 103 |
| 검색어 목록, poster | 12,003 | 8.3 | 9.9 | 183 |
| 회원 한 명의 등급 집계 | 11 | 0.8 | 1.9 | 208 |

- 비운 뒤에도 목록과 검색은 10 ms 안쪽이다.
- 디스크는 개발 기계의 SSD다. 컨테이너가 읽는 파일은 호스트의 파일 캐시에 남아 있을 수 있다. 운영 디스크의 값은 재지 않았다.
- 일 배치 한 번의 GRADE step은 4,851 ms다. 다른 step과 왕복 시간의 영향은 [앱과 DB 사이의 지연에 따른 일 배치](batch-latency.md)에 있다.
