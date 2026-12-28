# ERD · 테이블 정의서

- DB: MySQL 8, `utf8mb4`, InnoDB, 격리 수준은 [ARCHITECTURE](ARCHITECTURE.md) "설정값"이다.
- 상태값은 ENUM 대신 `VARCHAR` 코드로 저장한다 (값 추가 시 스키마 변경이 필요 없게). 상태 값과 전이는 REQUIREMENTS 4절이 원본이다.
- PK는 `BIGINT AUTO_INCREMENT`다. 그렇지 않은 테이블은 `job_post_date`·`job_application_date`·`job_offer_date`·`seeker_post_date`·`common_code`·`daily_stat`(복합 PK), `common_code_group`·`grade_policy`(코드 PK), `notification_setting`(회원 id PK)이다.
- 시간은 `DATETIME`(Asia/Seoul, 소수 초 없음, 초 단위)이다. 시각 컬럼(`created_at`, `updated_at` 등)은 DB 기본값을 두지 않고 서비스가 `Clock`으로 채운다. 서비스는 `Clock`에서 얻은 시각을 초 단위로 버려(`truncatedTo(ChronoUnit.SECONDS)`) 저장하고, 저장된 시각과 비교할 때(예: `temporary_password_expires_at` > 지금)도 같은 방식으로 버린 값을 쓴다. 그래서 아래 표의 시각 컬럼 기본값은 "-"다.
- 입력 길이·범위 검증은 REQUIREMENTS 6절이 원본이다. 컬럼 길이는 그 값을 담을 수 있게 잡았다.
- 공통코드 컬럼(`region_code`, `crop_code`, `work_type_code`, `reason_type`. `seeker_post`의 같은 이름 컬럼 포함)은 FK를 두지 않는다. 서비스가 `CommonCodeService#requireActive`로 검사한다.
- 코드 값 컬럼은 정렬 규칙 `utf8mb4_0900_as_cs`다. 대소문자만 다른 코드를 같은 값으로 보지 않게 하고, 매퍼가 `CAST(... AS BINARY)` 같은 함수를 컬럼에 씌우지 않게 한다. 대상은 `common_code_group.group_code`, `common_code.group_code`·`code`, 공통코드 컬럼(`region_code`, `crop_code`, `work_type_code`, `reason_type`), `grade_policy.grade_code`와 등급을 담는 컬럼(`member.grade_code`, `grade_history.before_grade`·`after_grade`)이다. 이미 만든 테이블은 V3이 바꾸고, V4부터 만드는 테이블은 CREATE에서 이 정렬 규칙을 지정한다. 두 정렬 규칙이 다른 컬럼을 비교하면 MySQL이 오류를 내므로 빠뜨리지 않는다.
- FK의 ON DELETE는 `job_post_date`, `job_post_file`, `job_question`, `job_offer`의 `job_post_id`와 `job_offer_date`의 `offer_id`만 CASCADE다(`job_offer`는 OFFERED 제안이 있으면 공고를 지울 수 없어 끝난 제안만 함께 지워진다, REQUIREMENTS E-13). 나머지는 모두 RESTRICT다. `notification`은 FK를 두지 않는다. 공고 삭제(E-13)는 지원 이력이 없는 공고만 대상이지만 글 신고(`report.job_post_id`, RESTRICT)가 가리키는 공고는 FK에 걸리므로 E-13이 신고가 없을 때만 허용한다. 디스크의 사진 파일은 서비스가 커밋 후 지운다 ([ARCHITECTURE](ARCHITECTURE.md) "코드 구조").
- Spring Batch 메타 테이블(`BATCH_*`)은 Spring Batch 제공 스키마를 Flyway로 만든다.

## 핵심 테이블
공고부터 정산까지의 테이블만 그렸다. 전체는 아래 관계도에 있다.

```mermaid
erDiagram
    member ||--o{ job_post : "구인"
    member ||--o{ job_application : "구직"
    job_post ||--|{ job_post_date : "작업일과 수락 인원"
    job_post ||--o{ job_application : "지원"
    job_application ||--|{ job_application_date : "고른 날짜"
    job_application ||--o{ work_schedule : "날짜별 근무"
    job_application ||--o| settlement : "정산"
    job_application ||--o{ review : "평가"
```

## 관계도
```mermaid
erDiagram
    member ||--o{ member_history : "변경 이력"
    member ||--o{ grade_history : "등급 이력"
    grade_policy ||--o{ member : "현재 등급"
    member ||--o{ job_post : "구인"
    job_post ||--|{ job_post_date : "작업일"
    job_post ||--o{ job_post_file : "첨부"
    job_post ||--o{ job_question : "문의"
    member ||--o{ job_question : "질문"
    member ||--o{ notification : "알림(FK 없음)"
    member ||--o{ push_subscription : "푸시 구독(FK 없음)"
    member ||--o| notification_setting : "외부 알림 수신 설정(FK 없음)"
    notification ||--o| notification_outbox : "외부 발송 대기(FK 없음)"
    job_post ||--o{ job_application : "지원"
    member ||--o{ job_application : "구직"
    job_application ||--|{ job_application_date : "고른 날짜"
    job_application ||--o{ work_schedule : "날짜별 근무"
    work_schedule ||--o| attendance_dispute : "노쇼 이의"
    job_application ||--o| settlement : "정산"
    job_application ||--o{ review : "평가"
    common_code_group ||--|{ common_code : ""
    member ||--o{ report : "신고/피신고"
    report ||--o| member_block : "승인 시 차단(report.block_id)"
    member ||--o{ seeker_post : "구직 글"
    seeker_post ||--|{ seeker_post_date : "일할 수 있는 날"
    seeker_post |o--o{ job_offer : "제안을 받은 글"
    job_post ||--o{ job_offer : "제안한 공고"
    job_offer ||--|{ job_offer_date : "제안한 날짜"
    job_offer |o--o| job_application : "수락으로 만든 지원"
    member ||--o{ favorite_worker : "다시 부르기에 담은 구인자"
    member ||--o{ favorite_worker : "담긴 작업자"
```

## member — 회원
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| email | VARCHAR(100) | N | | UNIQUE. 정렬 규칙 `utf8mb4_0900_as_cs`(악센트가 다르면 다른 이메일. 소프트 하이픈·폭 없는 공백처럼 가중치 없는 문자는 무시한다. 가입·관리자 회원 등록은 ASCII 출력 문자만 받는다). 로그인 ID. 앞뒤 공백을 지운 소문자로 저장한다(REQUIREMENTS 6절). 탈퇴 시 `withdrawn_{id}@deleted.local`로 바꿔 재가입을 허용한다 (MEM-04) |
| password | VARCHAR(100) | N | | BCrypt 해시. 탈퇴 시 바꾸지 않는다 (MEM-04) |
| credential_version | INT | N | 0 | 비밀번호가 바뀔 때(본인 변경 MEM-03, 임시 비밀번호 발급 MEM-11) 1씩 올린다. 세션에 담은 값과 다르면 그 세션의 요청은 401 UNAUTHORIZED다 (V46) |
| name | VARCHAR(50) | N | | 입력 규칙은 REQUIREMENTS 6절. 탈퇴 시 `탈퇴회원` |
| phone | VARCHAR(100) | Y | NULL | 암호문 `v{키 버전}:{base64(IV + 암호문 + 태그)}`(AES-256-GCM). 이전이 끝나기 전의 평문 행은 `:`가 없어 구분된다. 평문은 REQUIREMENTS 6절 형식이라 20자 이하다. 탈퇴 시 NULL (PRV-01) |
| region_code | VARCHAR(20) | Y | NULL | 공통코드 REGION. 탈퇴 시 바꾸지 않는다 (MEM-04). 탈퇴 30일 뒤 PURGE_WITHDRAWN(E-39)만 NULL로 바꾼다 |
| member_type | VARCHAR(10) | N | | `USER`, `ADMIN` |
| status | VARCHAR(10) | N | `'ACTIVE'` | REQUIREMENTS 4.7절 값 |
| grade_code | VARCHAR(10) | Y | NULL | FK grade_policy. 관리자는 NULL, USER는 가입 시 `SPROUT` |
| grade_locked_until | DATE | Y | NULL | 관리자 지정 등급의 만료일. 지난 값도 지우지 않는다 (REQUIREMENTS 3절 산정 기준) |
| withdrawn_at | DATETIME | Y | NULL | 탈퇴 시각 |
| purged_at | DATETIME | Y | NULL | 탈퇴 회원의 남은 개인 데이터를 파기한 시각. 파기 대상은 REQUIREMENTS E-39. NULL이고 WITHDRAWN이면 아직 파기 전이다 (PRV-04) |
| terms_agreed_at | DATETIME | Y | NULL | 이용약관 동의 시각. 가입 시각과 같다. 관리자 등록·부트스트랩·시드 회원은 NULL. 탈퇴해도 지우지 않는다 (MEM-10) |
| privacy_agreed_at | DATETIME | Y | NULL | 개인정보 수집·이용 동의 시각. 규칙은 `terms_agreed_at`과 같다 |
| password_change_required | BOOLEAN | N | FALSE | 참이면 로그인한 세션이 비밀번호를 바꾸기 전까지 허용 목록 밖 API를 쓸 수 없다. 임시 비밀번호 발급(MEM-11), 관리자의 회원 등록(MEM-07), 부트스트랩 관리자 생성이 TRUE로, 본인 비밀번호 변경(MEM-03)이 FALSE로 쓴다 (V49) |
| temporary_password_expires_at | DATETIME | Y | NULL | 임시 비밀번호의 만료 시각. 발급 시각 + 24시간. 지나면 로그인이 403 TEMPORARY_PASSWORD_EXPIRED다. 본인 비밀번호 변경이 NULL로 지운다. 관리자가 등록한 회원(MEM-07)과 부트스트랩 관리자는 NULL이다 (V49) |
| otp_secret | VARBINARY(100) | Y | NULL | 관리자 인증 앱의 TOTP 비밀값을 전화번호와 같은 키로 암호화한 값(`v{키 버전}:{base64}`). 20바이트면 V52 전의 평문이고 다음 로그인이 암호문으로 바꾼다. NULL이면 등록하지 않았다. 등록 확인(MEM-13)이 `otp_pending_secret`에서 옮겨 쓰고, 분실 복구 SQL이 NULL로 지운다. `Member`로 읽지 않는다 (V50, V52) |
| otp_pending_secret | VARBINARY(100) | Y | NULL | 등록 중인 TOTP 비밀값. 형식은 `otp_secret`과 같다. 등록 시작이 쓰고 등록 확인이 NULL로 지운다 (V50, V52) |
| otp_last_step | BIGINT | Y | NULL | 마지막으로 받은 인증번호의 30초 간격 번호(유닉스 초 / 30). 이 값 이하의 간격은 다시 받지 않는다 (V50) |
| password_reset_requested_at | DATETIME | Y | NULL | 비밀번호 재설정을 요청한 시각. 비로그인 요청이 ACTIVE·SUSPENDED인 USER에게 쓰고 다시 요청하면 덮어쓴다. 임시 비밀번호 발급, 요청 무시, 탈퇴 처리가 NULL로 지운다. 요청이 쌓이는 테이블을 두지 않으려고 컬럼 하나로 둔다 (MEM-12) |
| created_at | DATETIME | N | - | |
| updated_at | DATETIME | N | - | |

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(email)` | 로그인, 가입·등록 중복 검사 |
| `(member_type, status)` | 등급 배치 대상 조회, 관리자 회원 검색의 유형·상태 조건, 기동 시 관리자 존재 확인 |
| `(grade_code)` (FK) | 관리자 회원 검색의 등급 조건 |
| `(grade_locked_until)` | 등급 증분 산정의 고정이 풀린 회원 (V45) |
| `(password_reset_requested_at)` | 관리자의 처리할 건수(재설정 요청 수와 가장 이른 요청) (V66) |
| `(status, purged_at)` | `PURGE_WITHDRAWN`의 파기 대상 조회(WITHDRAWN이고 `purged_at` NULL) |

`REENCRYPT_PHONE`의 대상(`phone`이 활성 버전 접두사로 시작하지 않는 행)은 접두사 부정 조건이라 인덱스를 쓰지 못하고 회원 표를 훑는다. 회원 수가 수만 건 규모라 하루 한 번의 전수 읽기로 받아들인다.

## member_history — 관리자 변경 이력
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| member_id | BIGINT | N | | FK member. 대상 회원 |
| admin_id | BIGINT | N | | FK member. 처리한 관리자 |
| action | VARCHAR(20) | N | | `CREATE`, `UPDATE`, `SUSPEND`, `RESUME`, `WITHDRAW`, `GRADE`, `PASSWORD_RESET`, `RESET_DISMISS` |
| changes | JSON | Y | NULL | 바뀐 항목의 이전·이후 값. 형식은 아래 표다. 비밀번호는 넣지 않는다. `phone`의 before·after 값은 `member.phone`과 같은 형식의 암호문이다(이전이 끝나기 전의 행은 평문, PRV-01) |
| reason | VARCHAR(500) | N | | 처리 사유. `CREATE`도 등록 사유를 저장한다 |
| created_at | DATETIME | N | - | |

| 인덱스 | 쓰는 조회 |
|---|---|
| `(member_id, created_at)` | 회원별 변경 이력 목록 (최신순) |
| `(admin_id)` (FK) | FK 검사 |

`changes`의 키는 API 필드 이름(camelCase)이다. 기본 형식은 `{"필드": {"before": 이전 값, "after": 이후 값}}`이고 바뀐 필드만 넣는다.

| action | changes |
|---|---|
| CREATE | 키는 `email`, `name`, `phone`, `regionCode`, `memberType`, `gradeCode` 여섯 개이고 각각 `{"after": 값}`만 둔다(`before` 없음). 값이 null이어도 키를 넣는다(예: ADMIN의 `gradeCode`, 요청에 없던 `regionCode`). password는 넣지 않는다. 등록 사유는 `reason` 컬럼에만 두고 changes에 넣지 않는다 |
| UPDATE | 바뀐 필드만 `{"before", "after"}`. 바뀐 필드가 없으면 행을 만들지 않는다 |
| SUSPEND, RESUME | `{"status": {"before":..., "after":...}, "reason": 처리 사유}` |
| WITHDRAW | `{"status": {"before":..., "after": "WITHDRAWN"}}`만 둔다. email·name·phone 같은 개인정보 값은 넣지 않는다 |
| PASSWORD_RESET | NULL. 임시 비밀번호와 해시는 넣지 않는다 (MEM-11) |
| RESET_DISMISS | NULL. 요청 무시 사유는 reason 컬럼에 둔다 (MEM-12) |
| GRADE | `{"gradeCode": {"before":..., "after":...}, "lockedUntil": {"before":..., "after":...}}`. 두 키는 값이 같아도 항상 넣는다(같으면 before = after). 위 기본 형식의 "바뀐 필드만"의 예외다. 관리자 등급 지정(GRD-03)만 남기고 등급 재산정 배치는 남기지 않는다 |

탈퇴 처리(본인·관리자)는 비식별 처리와 같은 트랜잭션에서 그 회원(`member_id`)의 모든 `member_history` 행의 `changes` 안에 있는 `email`·`name`·`phone` 값을 null로 바꾼다. 있는 `before`·`after` 키의 값만 null로 바꾸고 키는 남긴다(예: `{"name": {"before": null, "after": null}}`). 없는 키는 새로 만들지 않는다(CREATE 행은 `{"name": {"after": null}}`처럼 `after`만 남는다). 다른 키와 `reason` 컬럼은 바꾸지 않는다 (MEM-04).

## grade_policy — 등급 기준
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| grade_code | VARCHAR(10) | N | | PK. `SPROUT`, `NORMAL`, `GOOD`, `BEST` |
| grade_name | VARCHAR(20) | N | | 새싹, 일반, 우수, 최우수 |
| sort_order | INT | N | | 높을수록 상위. UNIQUE |
| min_completed | INT | N | | 최소 완료 건수 |
| min_rating | DECIMAL(2,1) | Y | NULL | 최소 평균 평점. NULL이면 제한 없음 |
| max_penalty | INT | Y | NULL | 최근 90일 최대 감점. NULL이면 제한 없음 |
| updated_at | DATETIME | N | - | |

| 인덱스 | 쓰는 조회 |
|---|---|
| PK `(grade_code)` | 등급 이름 조회, 기준 수정(P2) |
| UNIQUE `(sort_order)` | 기준 목록 정렬, 등급 배치의 높은 등급부터 판정 |

등급 배치가 어느 등급의 기준에도 맞지 않는 회원을 만나면 `IllegalStateException`으로 GRADE Step을 FAILED로 끝낸다(skip하지 않는다). 가장 낮은 등급의 기준이 비어 있지 않으면 생기는 경우다. 초기 데이터의 `SPROUT` 기준은 완료 0건이라 생기지 않고, 기준 수정(GRD-05, P2)을 만들 때 가장 낮은 등급의 기준을 막는다.

## grade_history — 등급 변경 이력
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| member_id | BIGINT | N | | FK member |
| before_grade | VARCHAR(10) | Y | NULL | 바뀌기 전 등급 |
| after_grade | VARCHAR(10) | N | | 바뀐 등급 |
| change_type | VARCHAR(10) | N | | `AUTO`, `MANUAL` |
| reason | VARCHAR(500) | Y | NULL | MANUAL이면 필수 |
| locked_until | DATE | Y | NULL | MANUAL 지정 만료일 |
| changed_by | BIGINT | Y | NULL | FK member. MANUAL이면 관리자, AUTO면 NULL |
| created_at | DATETIME | N | - | |

AUTO 이력은 계산한 등급이 현재와 다를 때만 남긴다. MANUAL 이력은 등급이 같아도 남기고 이때 `before_grade = after_grade`다 (REQUIREMENTS 3절 산정 기준). 같은 targetDate로 다시 돌리면 등급이 이미 바뀌어 있으므로 이력이 생기지 않는다.

| 인덱스 | 쓰는 조회 |
|---|---|
| `(member_id, created_at)` | 내 등급 이력 목록 (GRD-04, 최신순) |
| `(changed_by)` (FK) | FK 검사 |

## common_code_group — 공통코드 그룹
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| group_code | VARCHAR(20) | N | | PK. `REGION`, `CROP`, `WORK_TYPE`, `REPORT_REASON` |
| group_name | VARCHAR(50) | N | | 지역, 품목, 작업 종류, 신고 사유 |
| use_yn | CHAR(1) | N | `'Y'` | `Y`, `N` |

| 인덱스 | 쓰는 조회 |
|---|---|
| PK `(group_code)` | 그룹 존재 확인 (없는 그룹은 404) |

## common_code — 공통코드
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| group_code | VARCHAR(20) | N | | PK 1, FK common_code_group |
| code | VARCHAR(20) | N | | PK 2. 형식은 REQUIREMENTS 6절 |
| code_name | VARCHAR(50) | N | | |
| sort_order | INT | N | | 목록 정렬 순서 |
| use_yn | CHAR(1) | N | `'Y'` | 사용 중인 코드는 삭제하지 않고 `N`으로 끈다. `REPORT_REASON`은 관리자 수정 대상이 아니다(조회만) |

| 인덱스 | 쓰는 조회 |
|---|---|
| PK `(group_code, code)` | 그룹별 코드 목록(`ORDER BY sort_order`), 코드 유효성 검사, 코드 이름 조회 |

## job_post — 공고
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| poster_id | BIGINT | N | | FK member. 구인자 |
| title | VARCHAR(100) | N | | |
| region_code | VARCHAR(20) | N | | 공통코드 REGION |
| crop_code | VARCHAR(20) | N | | 공통코드 CROP. 품목 분류다 |
| work_type_code | VARCHAR(20) | N | | 공통코드 WORK_TYPE |
| work_detail | VARCHAR(30) | Y | NULL | 세부 작업(글). 규칙은 REQUIREMENTS 6절 "세부 작업" |
| address | VARCHAR(200) | N | | 작업 장소(글) |
| latitude | DECIMAL(9,6) | Y | NULL | 작업 장소 위도(WGS84). 새 공고는 항상 채운다(REQUIREMENTS E-30). 이 기능 전의 공고와 파기한 공고(REQUIREMENTS E-39)만 NULL이다. CHECK `latitude IS NULL OR latitude BETWEEN`(REQUIREMENTS 6절 범위) |
| longitude | DECIMAL(9,6) | Y | NULL | 작업 장소 경도. CHECK 범위는 REQUIREMENTS 6절 값. CHECK `(latitude IS NULL) = (longitude IS NULL)`로 둘이 함께 있거나 함께 없게 한다 |
| start_time | TIME | N | | 하루 작업 시작 시각 |
| end_time | TIME | Y | NULL | 하루 작업 끝 시각. V27이 없앤 열을 V63이 다시 만들었다. 그 전의 공고는 NULL이다. CHECK `end_time IS NULL OR end_time > start_time` |
| rest_minutes | INT | N | 0 | 하루 쉬는 시간(분). CHECK 범위는 REQUIREMENTS 6절 값 (V63) |
| headcount | INT | N | | 작업일마다 필요한 모집 인원. CHECK 범위는 REQUIREMENTS 6절 값. 수락 인원은 `job_post_date.accepted_count`가 날짜별로 센다(V22가 `job_post.accepted_count`를 없앴다) |
| daily_wage | INT | N | | 하루 급여(원). CHECK 범위는 REQUIREMENTS 6절 값. 일당 공고는 받은 값이고, 시급 공고는 서버가 계산한 값이다. 정렬, 최소 급여 조건, 정산은 이 열만 본다. 1,000원 단위는 일당일 때 MVC 요청 검증이 검사한다 |
| hourly_wage | INT | Y | NULL | 시급(원). NULL이면 일당 공고다. CHECK 범위는 REQUIREMENTS 6절 값, CHECK `hourly_wage IS NULL OR end_time IS NOT NULL` (V63) |
| description | TEXT | Y | NULL | |
| has_street_number | BOOLEAN | N | 생성 열(STORED) | 제목, 세부 작업, 설명에 번지 모양의 글자가 있으면 참이다. 비로그인 검색어 검색이 이런 공고를 뺀다. 정규식은 `PersonalDataMasker.HIDDEN_NUMBER_IN_SQL`과 같다 (V69) |
| first_work_date | DATE | N | | 작업일 최소. 검색과 배치용 |
| last_work_date | DATE | N | | 작업일 최대. 검색과 배치용 |
| status | VARCHAR(10) | N | `'OPEN'` | REQUIREMENTS 4.1절 값 |
| hidden_reason | VARCHAR(500) | Y | NULL | 관리자가 내린 사유. HIDDEN일 때만 있다 |
| hidden_by | BIGINT | Y | NULL | FK member. 내린 관리자. V20 이전에 REJECTED였던 행은 NULL이다 |
| hidden_at | DATETIME | Y | NULL | 내린 시각 |
| blinded_at | DATETIME | Y | NULL | 글 신고가 쌓여 임시로 가려진 시각. NULL이면 가려지지 않았다. 상태가 아니고 `status`를 바꾸지 않는다 (REQUIREMENTS E-33) |
| blind_cleared_at | DATETIME | Y | NULL | 관리자나 일 배치가 마지막으로 다시 보이게 한 시각. 값이 있으면 이 시각보다 뒤에 처음 신고한 신고자의 글 신고만 임시 가림에 센다 |
| request_key | VARCHAR(64) | Y | NULL | 등록 요청의 `Idempotency-Key` 헤더 값. 문자셋·정렬 규칙은 `ascii`·`ascii_bin`이라 대소문자를 가린다(키는 영문자·숫자·`-`뿐이다). 헤더 없이 등록한 공고와 V47 전의 공고는 NULL이다 (V47) |
| cancel_reason | VARCHAR(500) | Y | NULL | 취소 사유 |
| completed_at | DATETIME | Y | NULL | COMPLETED가 된 시각 (배치 실행 시각). 등급 완료 건수 집계용 |
| created_at | DATETIME | N | - | |
| updated_at | DATETIME | N | - | |

| 인덱스 | 쓰는 조회 |
|---|---|
| `(status, created_at, id)` | 기본 검색 목록 (`status = 'OPEN'`, `ORDER BY created_at DESC, id DESC`, 최신순). 최신순·일당순·작업일순의 다음 쪽은 각 정렬 인덱스의 range로 커서 다음 행부터 읽는다 |
| `(status, daily_wage, id)` | 일당 높은순(`wageDesc`) 검색 목록. 인덱스를 거꾸로 읽어 `daily_wage DESC, id DESC` 순서를 정렬 없이 준다. 최소 일당 조건의 범위로도 쓴다 (V44) |
| `(status, first_work_date)` | 작업일 조건·`workDateAsc` 정렬(끝에 붙는 기본키와 함께 `first_work_date, id` 순서를 정렬 없이 준다. 열을 더하지 않는다), 상태별 건수, 모집 마감 배치 대상 (`OPEN`, `first_work_date <= targetDate`) |
| `(status, blinded_at, poster_id)` | 기본 검색 건수(`countSearch`, 1,000건까지)와 작성자 검색 건수. 이 인덱스로 공고를 찾고, 첫 작업일은 공고 행에서 거르고, 작성자를 기본키로 붙인다. 조인 순서는 `STRAIGHT_JOIN`으로 고정하고, 검색 조건이 없을 때만 `FORCE INDEX`로 이 인덱스를 고정한다 (V42). V11의 `(status, poster_id)`를 바꾼 것이다 |
| UNIQUE `(poster_id, request_key)` | 같은 회원이 같은 키로 다시 등록하면 처음 공고를 찾는다. 동시에 들어온 두 번째 INSERT는 이 인덱스에서 실패한다(NULL은 여러 행 허용). FK `poster_id`도 이 인덱스에 붙는다. `(poster_id, status)`는 이 인덱스보다 뒤에 만든다 |
| `(region_code, status, first_work_date)` | 지역 + 기간 조건 검색과 건수 |
| `(status, last_work_date)` | 공고 완료 배치 대상 (`CLOSED`, `last_work_date <= targetDate`). 자동 출근과 출근 예정 알림의 대상 (`OPEN`, `CLOSED`, `HIDDEN`) |
| `(poster_id, status)` | 내 공고 목록(상태 조건), 탈퇴 조건(MEM-05)의 진행 중 공고 확인, 관리자 회원 상세 `activity`의 공고 수. 탈퇴 조건의 구인 쪽 ACCEPTED 지원 확인(`existsAcceptedOfPoster`)과 `acceptedAsPosterCount`는 그 회원의 공고를 이 인덱스만으로 읽고 지원을 `job_application`의 `(job_post_id, status, …)` 인덱스로 붙인다 |
| `(status, completed_at)` | 등급 배치의 구인자 완료 공고 수 |
| `(hidden_by)` | FK `hidden_by` 전용 |
| `(blinded_at)` | 관리자의 가려진 공고 목록(`blinded=true`, 가린 시각 오름차순)과 일 배치 RESTORE_BLINDED 대상. 검색 목록의 `blinded_at IS NULL` 조건은 기존 검색 인덱스로 읽은 행에서 거른다. 건수는 `(status, blinded_at, poster_id)`가 맡는다 |
| `(status, latitude, longitude)` | 반경 검색의 경계 상자(`status = 'OPEN'`, `latitude BETWEEN`, 인덱스 안에서 `longitude BETWEEN`)와 그 건수. 좌표가 NULL인 행은 조건에 맞지 않아 빠진다. 최신순·일당순·작업일순 목록은 `FORCE INDEX`로 이 인덱스만 쓴다. 거리순 목록과 위치 조건 건수는 `FORCE INDEX`로 이 인덱스와 `(region_code, status, first_work_date)` 가운데서 고른다. 최소 일당 조건이 있으면 `(status, daily_wage, id)`도 후보다 (REQUIREMENTS E-30) |

반경 검색 쿼리: 서비스가 반경(km)으로 위도·경도 경계 상자를 계산해 `BETWEEN` 조건으로 넘기고, 그 안의 행에만 `ST_Distance_Sphere(POINT(longitude, latitude), POINT(#{lng}, #{lat})) <= #{radiusKm} * 1000`을 건다(`POINT`의 인자 순서는 경도, 위도다. SRID는 쓰지 않는다). 거리 정렬은 같은 식으로 `ORDER BY distance ASC, id DESC`다. SPATIAL 인덱스를 쓰지 않는 이유: SPATIAL 인덱스는 NOT NULL 기하 컬럼이 필요한데 이 기능 전의 공고는 좌표가 없고, SRID 4326은 축 순서가 함수마다 달라 실수하기 쉽다.

인덱스 힌트를 두는 이유와 쓰지 않기로 한 인덱스는 [ARCHITECTURE](ARCHITECTURE.md#조회와-인덱스) "조회와 인덱스"에 있다. 쿼리별 기대 인덱스는 `JobSearchExplainTest`가 확인한다.

## job_post_date — 작업일
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| job_post_id | BIGINT | N | | PK 1, FK job_post ON DELETE CASCADE |
| work_date | DATE | N | | PK 2 |
| accepted_count | INT | N | 0 | 그 날짜의 수락 인원. 수락 상태(ACCEPTED, COMPLETED, NO_SHOW) 지원 중 `job_application_date`에 그 날짜가 있는 건수다. 취소하면 줄고 끝난 지원은 그대로 센다. `job_post` FOR UPDATE를 잡은 트랜잭션만 바꾼다. CHECK `accepted_count >= 0`. 모집 인원 이하라는 조건은 `job_post.headcount`를 보는 서비스가 지킨다(다른 테이블이라 CHECK로 못 건다) |

| 인덱스 | 쓰는 조회 |
|---|---|
| PK `(job_post_id, work_date)` | 공고 상세의 작업일 목록과 날짜별 수락 인원, 수락·제안의 날짜별 자리 확인, 모든 날짜가 찼는지 확인(공고의 작업일 수만큼의 행) |

수정(E-04)으로 작업일을 바꿀 수 있는 공고는 수락 상태(ACCEPTED, COMPLETED, NO_SHOW) 지원이 없어 `accepted_count`가 모두 0이다(ACCEPTED와 OFFERED는 진행 중 지원 규칙이, COMPLETED·NO_SHOW는 작업일 수정 금지 규칙이 막는다). 취소된 지원의 근무(출근이나 노쇼로 처리한 날)가 남은 공고도 작업일을 바꾸지 못해, 근무와 정산이 공고에 없는 날짜를 가리키지 않는다. 서비스는 작업일 행을 지우고 다시 넣으며 0으로 시작한다.

## job_post_file — 첨부
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| job_post_id | BIGINT | N | | FK job_post ON DELETE CASCADE |
| original_name | VARCHAR(255) | N | | 원본 이름(마지막 경로 구분자 뒤). 저장 경로에 쓰지 않는다 |
| stored_name | VARCHAR(100) | N | | UNIQUE. UUID 저장 이름. 파일은 `${UPLOAD_DIR}` 아래에 둔다 |
| content_type | VARCHAR(100) | N | | `image/jpeg`, `image/png`. 요청 헤더가 아니라 파일 시그니처로 판정한 값이다. 검사 규칙은 REQUIREMENTS 6절 |
| size_bytes | BIGINT | N | | |
| created_at | DATETIME | N | - | |

| 인덱스 | 쓰는 조회 |
|---|---|
| `(job_post_id, id)` | 공고의 사진 목록·장수 확인 |
| UNIQUE `(stored_name)` | 저장 이름 중복 방지 |

## job_question — 공고 문의
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| job_post_id | BIGINT | N | | FK job_post, ON DELETE CASCADE. 공고를 삭제하면 함께 지워진다 (E-18) |
| asker_id | BIGINT | N | | FK member. 질문자 |
| content | VARCHAR(500) | N | | 문의 내용. 고치지 않는다. 작성자가 탈퇴한 지 30일 뒤 PURGE_WITHDRAWN(E-39)만 바꾼다 |
| answer | VARCHAR(500) | Y | NULL | 구인자 답변. 다시 답변하면 덮어쓴다. 구인자가 탈퇴한 지 30일 뒤 PURGE_WITHDRAWN(E-39)이 `answered_at`과 함께 NULL로 바꾼다 |
| answered_at | DATETIME | Y | NULL | 마지막으로 답변한 시각 |
| created_at | DATETIME | N | - | |

규칙은 REQUIREMENTS E-18이다. 질문자·관리자의 삭제는 행을 지운다.

| 인덱스 | 쓰는 조회 |
|---|---|
| `(job_post_id, created_at)` | 공고별 문의 목록(최신순). FK `job_post_id` |
| `(asker_id, job_post_id)` | 한 회원이 한 공고에 남긴 문의 수(E-18). FK `asker_id` |

## job_application — 지원
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| job_post_id | BIGINT | N | | FK job_post |
| applicant_id | BIGINT | N | | FK member. 작업자 |
| status | VARCHAR(10) | N | `'APPLIED'` | REQUIREMENTS 4.2절 값 |
| canceled_by | VARCHAR(10) | Y | NULL | `APPLICANT`, `POSTER`, `SYSTEM`. CANCELED일 때만 값이 있다 |
| active_key | BIGINT | Y | 생성 컬럼 | 진행 중(APPLIED, ACCEPTED)이면 applicant_id, 아니면 NULL |
| applied_at | DATETIME | N | - | |
| decided_at | DATETIME | Y | NULL | 수락 또는 거절한 시각 |
| accepted_at | DATETIME | Y | NULL | 수락한 시각. 수락된 적이 있는지 판별에 쓴다 (취소돼도 남긴다) |
| canceled_at | DATETIME | Y | NULL | 취소 시각 |
| finished_at | DATETIME | Y | NULL | COMPLETED·NO_SHOW가 된 시각. 자동 출근이면 배치가 처리한 시각 (E-07) |
| cancel_reason | VARCHAR(500) | Y | NULL | 취소 API의 `reason`. 공고 취소(JOB-05)로 함께 취소된 지원은 공고의 `cancel_reason`을 복사한다. SYSTEM 취소는 NULL |
| reject_reason | VARCHAR(500) | Y | NULL | 거절 API의 `reason` |

```sql
active_key BIGINT GENERATED ALWAYS AS (
  CASE WHEN status IN ('APPLIED', 'ACCEPTED') THEN applicant_id END
) STORED
```

| 인덱스 | 쓰는 조회 |
|---|---|
| `(job_post_id)` | FK `job_post_id` 전용. 상태를 바꾸는 UPDATE가 부모 `job_post`를 잠그지 않게 한다 |
| `(applicant_id)` | FK `applicant_id` 전용. 상태를 바꾸는 UPDATE가 부모 `member`를 잠그지 않게 한다 |
| UNIQUE `(active_key, job_post_id)` | 같은 공고에 진행 중 지원은 하나만. 끝난 지원은 NULL이라 여러 건 남을 수 있어 재지원이 가능하다. `job_post_id`로 시작하지 않게 둔다(InnoDB는 FK 인덱스로 UNIQUE를 먼저 고른다) |
| `(job_post_id, applicant_id, status)` | REJECTED 이력 확인(E-06), 공고별 지원자 목록(앞 열), 진행 중·전체 지원 유무(E-04, E-13), 모집 마감 배치의 APPLIED 취소 |
| `(applicant_id, status)` | 내 지원 목록, 탈퇴 조건(MEM-05)의 ACCEPTED 확인, 정지·탈퇴·차단 시 APPLIED 취소, 등급 배치의 작업자 완료 건수 |
| `(status, finished_at, applicant_id)` | 등급 증분 산정의 작업자 완료가 들어오거나 빠진 회원 (V45) |
| `(canceled_by, canceled_at)` | 등급 증분 산정의 구인자 직전 취소가 들어오거나 빠진 공고 (V45) |
| `(status, applied_at)` | 일 배치 EXPIRE_APPLICATIONS의 응답 기한 대상 조회(`status = 'APPLIED' AND applied_at < 기준 시각`, REQUIREMENTS E-31). 이 인덱스가 없으면 배치가 매일 지원 전체를 훑는다 |
| `(job_post_id, status, canceled_by, canceled_at, accepted_at)` | 등급 산정의 구인자 지각 취소 집계. `job_application`을 이 인덱스만으로 읽는다(커버링, V43). 탈퇴 조건(MEM-05)의 구인 쪽 ACCEPTED 지원 확인(`existsAcceptedOfPoster`)과 관리자 회원 상세의 `acceptedAsPosterCount`도 앞 두 열(`job_post_id`, `status`)로 이 인덱스만 읽는다. 공고를 먼저 읽고 지원을 이 인덱스로 붙인다. 앞 열이 기존 `(job_post_id)` FK 인덱스와 겹치지만 그 인덱스를 지우면 상태 UPDATE가 `job_post`를 잠근다. 지우지 않는다 |

재지원 가능 여부(E-06): `SELECT EXISTS (SELECT 1 FROM job_application WHERE job_post_id = #{postId} AND applicant_id = #{memberId} AND status = 'REJECTED')`가 참이면 불가다. REJECTED 행은 지우지 않으므로 별도 컬럼은 두지 않는다.

## job_application_date — 지원이 고른 날짜
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| application_id | BIGINT | N | | PK 1, FK job_application (ON DELETE RESTRICT) |
| work_date | DATE | N | | PK 2. 그 공고의 작업일 중 하나. 서비스가 지원할 때 검사한다(`job_post_date`를 가리키는 FK는 두지 않는다. 취소·거절된 지원의 날짜가 공고 수정의 작업일 교체에 막히지 않게 하려는 것이다) |

| 인덱스 | 쓰는 조회 |
|---|---|
| PK `(application_id, work_date)` | 지원의 고른 날짜 목록, 수락 시 근무 생성, 날짜별 수락 인원 증감, 자동 승계 후보의 날짜 확인 (REQUIREMENTS E-27, E-28) |
| `(work_date)` | 일 배치 REMIND_WORK의 작업 전날 알림 대상(`work_date = targetDate + 2일`). 지원 id는 기본키로 인덱스에 함께 들어 있다 (V40) |

지원마다 행이 하나 이상 있고 INSERT만 한다(UPDATE·DELETE 없음). 수락해도 바꾸지 않는다. `work_schedule`은 수락된 지원의 이 날짜마다 만든다.

## work_schedule — 날짜별 근무
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| application_id | BIGINT | N | | FK job_application |
| worker_id | BIGINT | N | | FK member. 지원의 applicant_id와 같다 |
| work_date | DATE | N | | |
| attendance | VARCHAR(10) | N | `'PENDING'` | REQUIREMENTS 4.3절 값 |
| checked_at | DATETIME | Y | NULL | 처리 시각. 이의 판정이면 판정 시각 |
| checked_by | VARCHAR(10) | Y | NULL | `POSTER`, `SYSTEM`, `ADMIN`. PENDING이면 NULL. DISPUTED는 구인자의 노쇼 처리 값(`POSTER`)을 그대로 둔다 |
| checkin_at | DATETIME | Y | NULL | 작업자 출근 신고 시각 (E-20). 신고 전이면 NULL |
| checkin_type | VARCHAR(10) | Y | NULL | `SELF`, `CODE` (E-20). `checkin_at`과 함께 채운다 |
| checkin_code | CHAR(6) | N | | 현장 확인 코드. 숫자 6자리. 수락할 때 근무마다 `SecureRandom`으로 만든다. V15는 이미 있는 행을 임의 값으로 채운다 (E-20) |
| checkin_fail_count | INT | N | 0 | 현장 확인 코드 입력 실패 횟수 (E-20, REQUIREMENTS 6절 한도) |

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(worker_id, work_date)` | 같은 날 두 곳에서 일할 수 없음(APP-03). 작업자별 최근 90일 노쇼 날수. 자동 승계 후보 가운데 같은 날 다른 근무가 있는 지원 찾기(APP-05) |
| `(application_id, work_date)` | 지원의 근무 목록, 완료 판정, 취소 시 남은 근무 처리, 작업일 수정 가드의 근무 유무(E-04) |
| `(attendance, work_date)` | 자동 출근 배치 대상 (E-01) |

자동 출근(E-01)과 취소 시 SYSTEM 출근(E-16), 이의 인정(ADMIN, E-21)으로 ATTENDED가 된 날은 정산과 완료 판정에서 구인자가 체크한 것과 똑같이 출근으로 센다.

`checkin_code`는 그 근무의 구인자에게만 보인다(API `ScheduleItem.checkinCode`). 시드가 `work_schedule`을 넣을 때도 `checkin_code`를 채운다.

## attendance_dispute — 노쇼 이의
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| schedule_id | BIGINT | N | | FK work_schedule. UNIQUE (근무 하나에 이의 한 번, E-21) |
| application_id | BIGINT | N | | FK job_application |
| worker_id | BIGINT | N | | FK member. 이의를 낸 작업자 |
| poster_id | BIGINT | N | | FK member. 노쇼로 처리한 구인자 |
| reason | VARCHAR(500) | N | | 이의 사유 (REQUIREMENTS 6절) |
| no_show_at | DATETIME | N | | 구인자가 노쇼로 처리한 시각. 이의를 낼 때 `work_schedule.checked_at`을 복사한다(판정이 `checked_at`을 덮어쓰기 때문) |
| status | VARCHAR(10) | N | `'RECEIVED'` | REQUIREMENTS 4.8절 값 |
| admin_id | BIGINT | Y | NULL | FK member. 판정한 관리자 |
| admin_comment | VARCHAR(500) | Y | NULL | 판정 사유 |
| created_at | DATETIME | N | - | 이의를 낸 시각 |
| processed_at | DATETIME | Y | NULL | 판정 시각. 진 이의 집계 기준 (REQUIREMENTS 3절 산정 기준) |

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(schedule_id)` | 근무 하나에 이의 한 번, 근무 응답의 `dispute` 조인 |
| `(status, created_at)` | 관리자 이의 목록 (상태 필터, 최신순) |
| `(worker_id)`, `(poster_id)` | FK 전용. 상태를 바꿀 때 부모 `member`를 잠그지 않게 한다. INVISIBLE이라 조회 계획에는 쓰이지 않는다 (V60) |
| `(worker_id, status, processed_at)` | 등급 산정의 작업자 진 이의(DISMISSED) |
| `(poster_id, status, processed_at)` | 등급 산정의 구인자 진 이의(ACCEPTED) |
| `(processed_at)` | 등급 증분 산정의 진 이의가 들어오거나 빠진 회원 (V45) |
| `(application_id)` | FK, 지원의 이의 확인 |
| `(admin_id)` | FK |

이의 행은 지우지 않는다. 판정 뒤에도 사유와 결과가 남는다.

## settlement — 정산
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| application_id | BIGINT | N | | UNIQUE, FK job_application. 지원 건당 1건 |
| poster_id | BIGINT | N | | FK member. 구인자 |
| worker_id | BIGINT | N | | FK member. 작업자 |
| daily_wage | INT | N | | 생성 시점의 하루 급여 |
| hourly_wage | INT | Y | NULL | 생성 시점의 시급. 일당 공고는 NULL (V64) |
| work_minutes | INT | Y | NULL | 생성 시점의 하루 근무 시간(분). 일당 공고는 NULL (V64) |
| work_days | INT | N | | `attendance = 'ATTENDED'`인 날수 (`checked_by` 무관). 1 이상 |
| amount | INT | N | | daily_wage × work_days |
| status | VARCHAR(10) | N | `'UNPAID'` | REQUIREMENTS 4.4절 값 |
| paid_at | DATETIME | Y | NULL | 지급 완료 표시 시각 |
| created_at | DATETIME | N | - | 정산 엑셀 기간과 통계 정산액의 기준 |

출근한 날이 0일이면 정산을 만들지 않는다 (PAY-01).

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(application_id)` | 지원 건당 1건, 생성 멱등성 |
| `(poster_id)`, `(worker_id)` | FK 전용. 상태를 바꾸는 UPDATE가 `member`를 잠그지 않게 한다. 상태를 담은 인덱스는 이 인덱스들 뒤에 만든다 |
| `(poster_id, status)` | 구인자로 본 정산 목록, 탈퇴 조건의 UNPAID 확인 |
| `(worker_id, status)` | 작업자로 본 정산 목록 |
| `(created_at)` | 정산 엑셀 기간 조회, 통계 배치의 일별 정산액 |

## review — 평가
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| application_id | BIGINT | N | | FK job_application |
| reviewer_id | BIGINT | N | | FK member. 쓴 회원 |
| reviewee_id | BIGINT | N | | FK member. 받은 회원 |
| rating | TINYINT | N | | CHECK 범위는 REQUIREMENTS 6절 값 |
| comment | VARCHAR(500) | Y | NULL | |
| created_at | DATETIME | N | - | 등급 평점 집계 시점 기준 |

작성 기한과 대상은 E-07이다.

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(application_id, reviewer_id)` | 같은 지원에 한 사람이 한 번만 평가, `myReviewWritten` 판정 |
| `(reviewee_id, created_at, id, rating)` | 받은 평가 목록, 평균 평점(프로필, 공고 목록·상세의 구인자 평점, 등급 배치). 화면의 평균 평점은 인덱스만 읽는다. 등급 배치는 평가한 회원도 봐서 표를 읽는다. `id`는 최신순 목록의 정렬을 지킨다 (V62) |
| `(created_at, reviewee_id)` | 등급 증분 산정의 평가가 들어오거나 빠진 회원 (V45) |
| `(reviewer_id)` | FK 컬럼 인덱스(`reviewer_id`가 선두인 인덱스가 없다) |

## report — 신고
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| reporter_id | BIGINT | N | | FK member. 신고자 |
| target_id | BIGINT | N | | FK member. 신고당한 회원. 탈퇴 회원도 될 수 있다 |
| job_post_id | BIGINT | Y | NULL | FK job_post. 관련 공고 |
| application_id | BIGINT | Y | NULL | FK job_application. 관련 지원 |
| seeker_post_id | BIGINT | Y | NULL | FK seeker_post(ON DELETE RESTRICT). 관련 구직 글(구직 글 신고). job_post_id·application_id와 함께 채우지 않는다. 구직 글은 지우지 않아 이 FK로 막히는 삭제가 없다 |
| reason_type | VARCHAR(20) | N | | 공통코드 REPORT_REASON |
| content | VARCHAR(1000) | N | | |
| status | VARCHAR(10) | N | `'RECEIVED'` | REQUIREMENTS 4.5절 값 |
| active_key | BIGINT | Y | 생성 컬럼 | RECEIVED이면 target_id, 아니면 NULL |
| admin_id | BIGINT | Y | NULL | FK member. 처리한 관리자 |
| admin_comment | VARCHAR(500) | Y | NULL | 처리 사유 |
| block_id | BIGINT | Y | NULL | FK member_block. 승인 시 만들었거나 연결한 활성 차단. 기각이거나 차단 없는 승인(E-12)이면 NULL |
| created_at | DATETIME | N | - | |
| processed_at | DATETIME | Y | NULL | 처리 시각 |

승인(ACCEPTED) 시 `block_id`를 채운다. 같은 두 회원의 활성 차단이 없으면 새 차단의 id를, 이미 있으면 기존 활성 차단의 id를 넣는다 ([ARCHITECTURE](ARCHITECTURE.md) "동시성"). `report`와 `member_block`이 서로를 참조하므로 V8에서 두 테이블을 먼저 만든 뒤 `report.block_id`의 FK를 `ALTER TABLE`로 추가한다.

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(reporter_id, active_key)` | 같은 신고자가 같은 대상에 낸 처리 전 신고는 하나만(RPT-02). 앞 열은 내 신고 목록 |
| `(status, created_at)` | 관리자 신고 목록(상태·기간 조건, 최신순) |
| `(seeker_post_id)` | FK `seeker_post_id` 전용 |
| `(target_id)` | 받은 신고 수, 신고 상세의 과거 신고 |
| `(job_post_id)`, `(application_id)` (FK) | FK 검사 |
| `(admin_id)`, `(block_id)` (FK) | FK 검사(FK 컬럼 인덱스) |

## member_block — 회원 간 차단
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| member_low_id | BIGINT | N | | FK member. 두 회원 중 작은 id |
| member_high_id | BIGINT | N | | FK member. 두 회원 중 큰 id. CHECK `member_low_id < member_high_id` |
| report_id | BIGINT | Y | NULL | FK report. 이 차단을 만든 신고. 다른 신고가 나중에 연결돼도 바꾸지 않는다 |
| reason | VARCHAR(500) | N | | 차단 사유. 신고 승인의 처리 사유를 넣는다 |
| blocked_by | BIGINT | N | | FK member. 관리자 |
| active_key | BIGINT | Y | 생성 컬럼 | 해제 전(`released_at IS NULL`)이면 member_high_id, 아니면 NULL |
| created_at | DATETIME | N | - | |
| released_at | DATETIME | Y | NULL | 해제 시각. NULL이면 활성 (REQUIREMENTS 4.6절) |
| released_by | BIGINT | Y | NULL | FK member. 해제한 관리자 |
| release_reason | VARCHAR(500) | Y | NULL | |

차단은 양방향이라 두 id를 작은 순으로 저장해 한 쌍을 한 행으로 만든다.

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(member_low_id, active_key)` | 같은 두 회원의 활성 차단은 하나만. 두 회원 사이 활성 차단 확인(지원·검색) |
| `(member_high_id, released_at)` | 회원별 차단 목록, 활성 차단 수, 검색에서 조회자가 high 쪽일 때 |
| `(member_low_id, released_at)` | 회원별 차단 목록, 검색에서 조회자가 low 쪽일 때 |
| `(report_id)`, `(blocked_by)`, `(released_by)` (FK) | FK 검사 |

## seeker_post — 구직 글
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| member_id | BIGINT | N | | FK member. 작성자(구직자) |
| title | VARCHAR(100) | N | | |
| region_code | VARCHAR(20) | N | | 공통코드 REGION. `utf8mb4_0900_as_cs` |
| work_type_code | VARCHAR(20) | Y | NULL | 공통코드 WORK_TYPE. NULL이면 작업 종류 무관. `utf8mb4_0900_as_cs` |
| desired_wage | INT | N | | 희망 급여(원). CHECK 범위는 `desired_wage_type`에 따라 REQUIREMENTS 6절 값 |
| desired_wage_type | VARCHAR(10) | N | `'DAILY'` | `DAILY`나 `HOURLY` (V65) |
| intro | VARCHAR(1000) | Y | NULL | 소개 |
| first_available_date | DATE | N | | 날짜 최소 |
| last_available_date | DATE | N | | 날짜 최대. 진행 중 판정과 검색 조건(`>= 오늘`) |
| status | VARCHAR(10) | N | `'OPEN'` | REQUIREMENTS 4.9절 값 |
| open_key | BIGINT | Y | 생성 컬럼 | OPEN이면 member_id, 아니면 NULL. 회원마다 OPEN 하나(REQUIREMENTS E-24) |
| hidden_reason | VARCHAR(500) | Y | NULL | 관리자가 내린 사유 |
| hidden_by | BIGINT | Y | NULL | FK member. 내린 관리자 |
| hidden_at | DATETIME | Y | NULL | |
| blinded_at | DATETIME | Y | NULL | 글 신고가 쌓여 임시로 가려진 시각. NULL이면 가려지지 않았다. 상태가 아니다 (REQUIREMENTS E-33) |
| blind_cleared_at | DATETIME | Y | NULL | 관리자나 일 배치가 마지막으로 다시 보이게 한 시각. 값이 있으면 이 시각보다 뒤에 처음 신고한 신고자의 글 신고만 임시 가림에 센다 |
| closed_at | DATETIME | Y | NULL | CLOSED가 된 시각 |
| created_at | DATETIME | N | - | |
| updated_at | DATETIME | N | - | |

```sql
open_key BIGINT GENERATED ALWAYS AS (CASE WHEN status = 'OPEN' THEN member_id END) STORED
```

| 인덱스 | 쓰는 조회 |
|---|---|
| `(member_id)` | FK `member_id` 전용. 상태를 바꾸는 UPDATE가 부모 `member`를 잠그지 않게 한다 |
| `(hidden_by)` | FK `hidden_by` 전용 |
| `(blinded_at)` | 관리자의 가려진 구직 글 목록(`blinded=true`)과 일 배치 RESTORE_BLINDED 대상 |
| UNIQUE `(open_key)` | 회원마다 OPEN 구직 글 하나. 동시 등록의 뒤 건은 `DuplicateKeyException`을 Service가 잡아 409 DUPLICATE로 바꾼다([ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금") |
| `(status, created_at, id, last_available_date)` | 구직 글 검색 목록, 살필 끝 찾기, 커서 다음 쪽(`status = 'OPEN'`, 최신순). 날짜가 모두 지난 글은 인덱스 안에서 `last_available_date >= 오늘`로 거른다. 관리자 목록(상태 조건) |
| `(region_code, status, created_at)` | 지역 조건 검색. 살필 끝이 있는 검색 목록은 `FORCE INDEX`로 최신순 인덱스와 이 인덱스 가운데서 고른다 |
| `(member_id, status, created_at)` | 내 구직 글 목록, 탈퇴 시 OPEN 구직 글 마감 |

## seeker_post_date — 구직 글 날짜
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| seeker_post_id | BIGINT | N | | PK 1, FK seeker_post |
| available_date | DATE | N | | PK 2 |

구직 글은 지우지 않으므로 ON DELETE는 RESTRICT다. 수정으로 날짜를 바꾸면 그 글의 행을 모두 지우고 다시 넣는다.

| 인덱스 | 쓰는 조회 |
|---|---|
| PK `(seeker_post_id, available_date)` | 상세·목록의 날짜, 검색의 기간 조건(`EXISTS`로 오늘 이후이고 `dateFrom`~`dateTo` 안인 날짜를 찾는다) |

## job_offer — 일 제안
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| job_post_id | BIGINT | N | | FK job_post ON DELETE CASCADE. 제안한 공고 |
| seeker_post_id | BIGINT | Y | NULL | FK seeker_post. 제안을 보낸 구직 글. 다시 부르기(E-43)로 보낸 제안은 NULL이다 |
| poster_id | BIGINT | N | | FK member. 구인자. 제안할 때의 `job_post.poster_id`이고 바뀌지 않는다(정지·차단 처리와 목록의 조건) |
| worker_id | BIGINT | N | | FK member. 구직자. 구직 글 제안은 제안할 때의 `seeker_post.member_id`, 다시 부르기 제안(`seeker_post_id` NULL)은 `favorite_worker.worker_id`이고 바뀌지 않는다 |
| status | VARCHAR(10) | N | `'OFFERED'` | REQUIREMENTS 4.10절 값 |
| canceled_by | VARCHAR(10) | Y | NULL | `POSTER`, `SYSTEM`. CANCELED일 때만 값이 있다 |
| message | VARCHAR(200) | Y | NULL | 구인자가 남긴 말. 구인자가 탈퇴한 지 30일 뒤 PURGE_WITHDRAWN(E-39)만 NULL로 바꾼다 |
| application_id | BIGINT | Y | NULL | FK job_application. 수락으로 만든 지원. ACCEPTED일 때만 값이 있다 |
| offered_key | BIGINT | Y | 생성 컬럼 | OFFERED면 worker_id, 아니면 NULL |
| offered_at | DATETIME | N | - | |
| responded_at | DATETIME | Y | NULL | 수락·거절한 시각 |
| canceled_at | DATETIME | Y | NULL | 취소 시각 |

```sql
offered_key BIGINT GENERATED ALWAYS AS (CASE WHEN status = 'OFFERED' THEN worker_id END) STORED
```

| 인덱스 | 쓰는 조회 |
|---|---|
| `(job_post_id)`, `(seeker_post_id)`, `(poster_id)`, `(worker_id)`, `(application_id)` | FK 전용. 상태를 바꾸는 UPDATE가 부모를 잠그지 않게 한다. 상태·생성 컬럼을 담은 인덱스는 이 인덱스들 뒤에 만든다 |
| UNIQUE `(offered_key, job_post_id)` | 같은 공고·같은 구직자에 OFFERED 제안 하나. FK 열로 시작하지 않게 둔다 |
| `(job_post_id, offered_at)` | 공고별 보낸 제안 목록(상태를 거르지 않을 때). 제안이 쌓여도 한 쪽만 읽는다 (V67) |
| `(job_post_id, status, offered_at)` | 공고별 보낸 제안 목록(상태를 거를 때), 공고의 OFFERED 제안 수(REQUIREMENTS 6절 한도, E-04·E-13 판정), 공고 취소·모집 마감의 SYSTEM 취소 대상 |
| `(job_post_id, worker_id, status)` | 같은 공고·구직자의 DECLINED 이력 확인과 오늘 보낸 제안 수(REQUIREMENTS E-25) |
| `(worker_id, status, offered_at)` | 받은 제안 목록, 정지·탈퇴·차단의 SYSTEM 취소 대상 |
| `(poster_id, status)` | 정지·차단의 SYSTEM 취소 대상(구인자 쪽) |

## job_offer_date — 제안한 날짜
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| offer_id | BIGINT | N | | PK 1, FK job_offer ON DELETE CASCADE (공고를 지울 때 끝난 제안과 함께 지워진다) |
| work_date | DATE | N | | PK 2. 그 공고의 작업일 중 하나. 서비스가 제안할 때 검사한다 |

| 인덱스 | 쓰는 조회 |
|---|---|
| PK `(offer_id, work_date)` | 제안의 날짜 목록, 제안 수락 시 지원의 날짜·근무 생성 (REQUIREMENTS E-29) |

제안마다 행이 하나 이상 있고 INSERT만 한다.

## favorite_worker — 다시 부르기
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| poster_id | BIGINT | N | | FK member. 담은 구인자 |
| worker_id | BIGINT | N | | FK member. 담긴 작업자 |
| created_at | DATETIME | N | - | 담은 시각. 목록은 이 시각의 최신순이다 |

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(poster_id, worker_id)` | 같은 작업자를 두 번 담지 못함(E-43 DUPLICATE). 담은 사이인지 확인. `poster_id`로 시작하는 FK 인덱스를 겸한다 |
| `(worker_id)` | FK 전용. 탈퇴 파기(E-39)가 `worker_id`로도 지운다 |

행은 INSERT와 DELETE만 한다(UPDATE 없음). 빼면 행을 지운다(E-43). 회원을 지우는 경로가 없어 `ON DELETE` 규칙은 두지 않는다. 담을 때의 COMPLETED 판정은 `job_application`(`applicant_id`, `status`)과 `job_post.poster_id`를 읽으며 이 테이블에 저장하지 않는다. 새 테이블은 잠금 순서의 맨 끝(`job_offer` 뒤)에 둔다. 담기는 구인자·작업자 `member`를 id 오름차순으로 FOR SHARE 잠근 뒤 `favorite_worker`에 INSERT하고(작업자의 정지·탈퇴와 겹치지 않게 한다), 빼기는 `member`를 잠그지 않는다.

## notification — 알림
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| member_id | BIGINT | N | | 받는 회원 id. FK 없음 |
| type | VARCHAR(40) | N | | API "알림"의 종류 표 값 |
| message | VARCHAR(200) | N | | 만들 때의 공고 제목을 넣은 문구. 구직 글 알림은 구직 글 제목, 등급 알림은 새 등급 이름을 넣는다. 뒤에 고치지 않는다 |
| job_post_id | BIGINT | Y | NULL | 관련 공고 id. FK 없음. 공고가 삭제돼도 남는다. 구직 글 알림과 등급 알림은 NULL이다(V25가 NULL을 허용한다. 종류는 API "알림"의 종류 표) |
| application_id | BIGINT | Y | NULL | 관련 지원 id. FK 없음. 채우는 종류는 API "알림"의 종류 표 |
| read_at | DATETIME | Y | NULL | 읽은 시각. NULL이면 안 읽음 |
| dedupe_key | VARCHAR(80) | Y | NULL | 같은 사건의 알림을 한 번만 만드는 키. AUTO_ATTENDANCE_SOON은 `AUTO_ATTENDANCE_SOON:{지원 id}`(V41), WORK_REMINDER는 `WORK_REMINDER:{지원 id}:{작업일}`, WEATHER_ALERT는 `WEATHER_ALERT:{공고 id}:{작업일}:{회원 id}`. 다른 종류는 NULL이다. 대상 조회가 이미 같은 키의 알림이 있는 대상을 뺀다. 조회 뒤 같은 키가 먼저 들어가면 유일 인덱스 때문에 INSERT가 실패하고, `notifyEach`가 이미 있는 키를 빼고 한 번 다시 넣는다. 또 실패하면 Step이 롤백된다(REQUIREMENTS E-35, E-38) |
| created_at | DATETIME | N | - | |

FK를 두지 않는다(FK가 있으면 INSERT가 부모 행을 잠가 잠금 순서를 어긴다). 만든 날부터 90일이 지난 알림은 일 배치 PURGE_NOTIFICATIONS가 지운다 (E-19). 탈퇴 30일 뒤 PURGE_WITHDRAWN(E-39)은 그 회원의 알림을 모두 지운다.

| 인덱스 | 쓰는 조회 |
|---|---|
| `(member_id, created_at)` | 내 알림 목록(최신순) |
| `(member_id, read_at)` | 안 읽은 개수, 모두 읽음 처리 |
| UNIQUE `(dedupe_key DESC)` | 자동 출근 예정·작업 전날·날씨 경보 알림의 중복 방지(NULL은 여러 행 허용). 내림차순이라 NULL이 모든 키 뒤에 놓인다. 중복 키를 만난 트랜잭션이 키 앞 간격을 잠가도 키 없는 알림의 INSERT는 기다리지 않는다 (V68). ATTENDANCE_NOTICE, REMIND_WORK, ALERT_WEATHER의 대상 조회가 이미 만든 알림을 찾는다 |
| `(created_at)` | PURGE_NOTIFICATIONS가 보관 기간이 지난 알림을 오래된 순서로 고른다 (V51) |

## push_subscription — 푸시 구독
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| member_id | BIGINT | N | | 구독한 회원 id. FK 없음(알림과 같은 이유) |
| endpoint | VARCHAR(500) | N | | 푸시 서비스 주소. 규칙은 REQUIREMENTS 6절. 유일하다. 기기 식별 값이라 로그에 남기지 않는다 |
| p256dh | VARCHAR(100) | N | | 브라우저의 공개 키(URL 안전 Base64) |
| auth | VARCHAR(50) | N | | 인증 비밀(URL 안전 Base64). 로그에 남기지 않는다 |
| created_at | DATETIME | N | - | 지금 소유한 회원이 처음 저장한 시각. 소유가 바뀌면 그 시각으로 바꾼다. 6번째 구독을 저장하면 가장 작은 값을 지운다 |
| updated_at | DATETIME | N | - | 키를 갱신하거나 소유가 바뀐 시각 |

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(endpoint)` | 같은 endpoint 다시 저장·소유 이전·해지. endpoint 컬럼은 `CHARACTER SET ascii COLLATE ascii_bin`이라 유일 인덱스가 500바이트이고 대소문자를 구분한다(푸시 서비스의 토큰은 대소문자가 다르면 다른 구독이다) |
| `(member_id, created_at)` | 발송 때 회원의 구독 목록, 5개 초과 시 가장 오래된 구독 찾기, 탈퇴 파기(REQUIREMENTS E-39) |

## notification_setting — 외부 알림 수신 설정
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| member_id | BIGINT | N | | PK. FK 없음. 탈퇴 30일 뒤 PURGE_WITHDRAWN(E-39)이 지운다 |
| push_enabled | BOOLEAN | N | TRUE | 푸시 수신. 행이 없으면 켬이다. 값을 바꿀 때 `INSERT... ON DUPLICATE KEY UPDATE`로 만든다 |
| updated_at | DATETIME | N | - | |

## notification_outbox — 외부 알림 발송 대기
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| notification_id | BIGINT | N | | 보낼 알림. FK 없음. 유일하다. 알림 행이 지워지면(REQUIREMENTS E-39) 발송기가 SKIPPED로 닫는다 |
| member_id | BIGINT | N | | 받는 회원. 알림의 값을 복사한다(읽을 때 알림을 조인하지 않으려는 것이다) |
| type | VARCHAR(30) | N | | 알림 종류. 알림의 값을 복사한다. 알림 행이 지워져도 관리자 목록이 종류를 보이게 한다 |
| channel | VARCHAR(20) | N | `WEB_PUSH` | 발송 채널 |
| status | VARCHAR(10) | N | `PENDING` | PENDING / SENT / SKIPPED / FAILED (REQUIREMENTS E-35) |
| attempt_count | INT | N | 0 | 발송을 시작한 횟수. 보내기 전에 늘린다. 5번째 시도도 일시 실패거나 결과를 쓰지 못했으면 FAILED. 읽은 값과 같을 때만 늘려, 서버가 여러 대여도 한 서버만 그 시도를 가져간다 |
| retrying | BOOLEAN | N | 생성 컬럼 | `attempt_count > 0`인 VIRTUAL 생성 컬럼. 처음 보내는 행과 재시도 행을 인덱스로 나누어 읽는다 (V53) |
| send_after | DATETIME | N | - | 이 시각 전과 이 시각 + 24시간 뒤에는 보내지 않는다. 관리자가 다시 보내면 그때로 바꾼다(REQUIREMENTS E-35) |
| next_attempt_at | DATETIME | N | - | 다음 시도 시각. 처음에는 `send_after`와 같고, 보내기 전에 다음 간격만큼 미룬다. PENDING일 때만 뜻이 있다 |
| last_error | VARCHAR(100) | Y | NULL | 마지막 일시 실패의 오류. 5번째 시도의 결과를 쓰지 못했으면 `결과 미확인`(100자). 구독 endpoint와 키를 넣지 않는다 |
| sent_at | DATETIME | Y | NULL | SENT·SKIPPED가 된 시각 |
| created_at | DATETIME | N | - | |

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(notification_id)` | 알림당 한 행 |
| `(status, retrying, next_attempt_at)` | 발송기의 대기 행 읽기. `next_attempt_at`, `id` 순서로 읽는다 (V54) |
| `(status, send_after, next_attempt_at)` | 관리자 요약(최근 7일) |
| `(status, id)` | 관리자 목록·상태별 건수 |
| `(created_at)` | PURGE_NOTIFICATIONS가 보관 기간이 지난 행을 오래된 순서로 고른다 (V51) |

메시지 문구(`message`)는 `notification.message`를 읽어 만들고 outbox에 복사하지 않는다(개인 문구가 남지 않게 한다, REQUIREMENTS E-39). `member_id`와 `type`은 개인 문구가 아니라 복사한다. SENT·SKIPPED·FAILED 행은 만든 날부터 30일이 지나면 일 배치 PURGE_NOTIFICATIONS가 지운다. PENDING은 알림과 같이 90일이 지나면 지운다 (E-35).

## weather_forecast — 기상청 단기예보
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| nx | SMALLINT | N | | 기상청 격자 X (1~149) |
| ny | SMALLINT | N | | 기상청 격자 Y (1~253) |
| fcst_at | DATETIME | N | | 예보 시각(KST). 응답의 `fcstDate`+`fcstTime`을 바꾼 값 |
| base_at | DATETIME | N | | 발표 시각(KST). 요청에 쓴 `base_date`+`base_time` |
| tmp | SMALLINT | Y | NULL | TMP 1시간 기온(℃) |
| pop | TINYINT | Y | NULL | POP 강수확률(%) |
| pty | TINYINT | Y | NULL | PTY 강수형태. 0 없음, 1 비, 2 비/눈, 3 눈, 4 소나기 |
| sky | TINYINT | Y | NULL | SKY 하늘상태. 1 맑음, 3 구름많음, 4 흐림 |
| wsd | DECIMAL(4,1) | Y | NULL | WSD 풍속(m/s) |
| pcp | VARCHAR(20) | Y | NULL | PCP 1시간 강수량 범주 글(`강수없음`, `1.0mm 미만` 같은 값, 그대로) |
| sno | VARCHAR(20) | Y | NULL | SNO 1시간 신적설 범주 글(그대로) |
| fetched_at | DATETIME | N | - | 받은 시각 |

| 인덱스 | 쓰는 조회 |
|---|---|
| UNIQUE `(nx, ny, fcst_at)` | 업서트(`ON DUPLICATE KEY UPDATE`는 `base_at`이 같거나 새 값일 때만 값을 바꾼다), 판정·상세의 격자별 시간 범위 읽기, 저장된 발표 시각 확인(`MAX(base_at)`) |
| `(fcst_at)` | 어제 이전 행 지우기 |

요소가 응답에 없거나 결측값(900 이상, -900 이하)이면 그 컬럼은 NULL이다. 판정은 NULL 값을 해당하지 않음으로 본다. 코드값의 원본은 기상청 단기예보 요소표이고 쓰는 방식은 REQUIREMENTS E-37이 정한다.

## daily_stat — 일 통계
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| stat_date | DATE | N | | PK 1 |
| region_code | VARCHAR(20) | N | | PK 2. REGION 코드마다 한 행 (0건도 행을 둔다) |
| posted_count | INT | N | 0 | 첫 작업일이 stat_date인 OPEN·CLOSED·COMPLETED 공고(E-09) 수. HIDDEN은 세지 않는다. 이미 센 날의 행은 공고를 내려도 고치지 않는다 |
| headcount_sum | INT | N | 0 | 위 공고의 `모집 인원 × 작업일 수` 합, 인일 (매칭률 분모, REQUIREMENTS E-09) |
| accepted_count | INT | N | 0 | 위 공고의 `job_post_date.accepted_count` 합, 인일 (매칭률 분자) |
| application_count | INT | N | 0 | `applied_at`의 날짜가 stat_date인 지원 수. 공고의 region_code로 묶는다 |
| settlement_amount | BIGINT | N | 0 | `created_at`의 날짜가 stat_date인 정산 금액 합. 공고의 region_code로 묶는다 |

집계 방식과 매칭률 계산식은 [ARCHITECTURE](ARCHITECTURE.md) "일 배치"의 STATS다.

| 인덱스 | 쓰는 조회 |
|---|---|
| PK `(stat_date, region_code)` | 기간·지역 통계 조회, 배치 덮어쓰기(`INSERT... ON DUPLICATE KEY UPDATE`) |

## admin_access_log — 관리자 개인정보 접근 기록
| 컬럼 | 타입 | NULL | 기본값 | 설명 |
|---|---|---|---|---|
| id | BIGINT | N | AUTO_INCREMENT | PK |
| admin_id | BIGINT | N | | 접근한 관리자 id. FK 없음 |
| action | VARCHAR(20) | N | | `MEMBER_VIEW`, `MEMBER_EXCEL`, `SETTLEMENT_EXCEL` |
| target_member_id | BIGINT | Y | NULL | 대상 회원 id. FK 없음. `MEMBER_VIEW`는 열어 본 회원이고 엑셀은 NULL이다 |
| summary | VARCHAR(200) | Y | NULL | 조건과 행 수. 예: `기간 2026-12-01~2026-12-15, 120행`. 이름·이메일·전화번호 값을 넣지 않는다 |
| created_at | DATETIME | N | - | 접근 시각 |

FK를 두지 않는 이유는 알림과 같다. 관리자나 회원 행을 지워도(탈퇴는 행을 지우지 않는다) 기록이 남아야 하고 INSERT가 부모 행을 잠그면 잠금 순서를 어긴다. 기록은 지우지 않는다 (E-40).

| 인덱스 | 쓰는 조회 |
|---|---|
| `(action, id)` | 관리자 접근 기록 조회의 행위 필터(최신순) |
| `(admin_id, id)` | 관리자 접근 기록 조회의 관리자 필터(최신순) |

## 등급 산정이 쓰는 컬럼
계산 규칙은 REQUIREMENTS 3절 산정 기준이 원본이다. 아래는 규칙의 각 항목을 어느 컬럼으로 계산하는지다. 등급 판정의 완료 건수와 평균 평점은 아래 시각 컬럼(`finished_at`, `completed_at`, `review.created_at`)에 최근 1년 조건을 더한다(REQUIREMENTS 3절 "등급 판정 값"). 프로필이 쓰는 전체 기간 값과 같은 식을 쓰고 기간 조건만 다르다.

| 항목 | 컬럼 |
|---|---|
| 작업자 완료 건수 | `job_application.status = 'COMPLETED'`, `finished_at` |
| 구인자 완료 건수 | `job_post.status = 'COMPLETED'`, `completed_at`, 그 공고의 COMPLETED 지원 존재 |
| 평균 평점 | `review.reviewee_id`, `rating`, `created_at` |
| 노쇼 | `work_schedule.worker_id`, `attendance = 'NO_SHOW'`, `work_date` |
| 진 이의 | 작업자: `attendance_dispute.worker_id`, `status = 'DISMISSED'`, `processed_at` / 구인자: `attendance_dispute.poster_id`, `status = 'ACCEPTED'`, `processed_at` |
| 구인자 직전 취소 | `job_application.accepted_at IS NOT NULL`, `status = 'CANCELED'`, `canceled_by = 'POSTER'`, `canceled_at`, `job_post.first_work_date`, `job_post.poster_id` |
| 대상 회원 | `member.member_type`, `status`, `grade_locked_until` |

증분 산정(REQUIREMENTS 3절 "산정 범위")은 위 시각 컬럼에 아래 컬럼을 더 읽어 대상을 고른다.

| 바뀐 일 | 컬럼 |
|---|---|
| 앞 날짜 근무를 늦게 노쇼로 처리 | `work_schedule.checked_at` |
| 노쇼에 이의를 냄 | `attendance_dispute.created_at` |
| 취소가 있던 공고의 첫 작업일 변경 | `job_post.updated_at` |
| 등급 기준 변경(전체 산정) | `grade_policy.updated_at` |
| 지난 실행의 기준일과 결과 | `BATCH_STEP_EXECUTION`, `BATCH_JOB_EXECUTION_PARAMS`의 `targetDate` |

## 초기 데이터
공통코드는 V1, `grade_policy`는 V2 마이그레이션에서 넣는다.

### grade_policy
값은 REQUIREMENTS 3절 산정 기준 표와 같다.

| grade_code | grade_name | sort_order | min_completed | min_rating | max_penalty |
|---|---|---|---|---|---|
| SPROUT | 새싹 | 1 | 0 | NULL | NULL |
| NORMAL | 일반 | 2 | 3 | 3.0 | 2 |
| GOOD | 우수 | 3 | 10 | 4.0 | 1 |
| BEST | 최우수 | 4 | 30 | 4.5 | 0 |

### common_code_group / common_code
그룹 이름은 `REGION` 지역, `CROP` 품목(V28이 "작물"에서 바꿨다), `WORK_TYPE` 작업 종류, `REPORT_REASON` 신고 사유다. 아래 표의 코드는 모두 `use_yn = 'Y'`다. V28이 사용 안 함으로 바꾼 옛 작물 코드는 표 아래에 적는다. 코드의 `sort_order`는 그룹 안에서 아래 표에 적은 순서대로 1부터 매긴다.

| 그룹 | 코드 : 이름 |
|---|---|
| REGION | `11` 서울, `26` 부산, `27` 대구, `28` 인천, `29` 광주, `30` 대전, `31` 울산, `36` 세종, `41` 경기, `51` 강원, `43` 충북, `44` 충남, `52` 전북, `46` 전남, `47` 경북, `48` 경남, `50` 제주 |
| CROP | `FRUIT` 과수, `VEGETABLE` 채소, `GRAIN` 식량작물, `SPECIAL` 특용작물, `LIVESTOCK` 축산, `ETC` 기타 |
| WORK_TYPE | `HARVEST` 수확, `SOW_PLANT` 파종·정식, `THINNING` 적과·순지르기, `WEEDING` 제초, `PACKING` 포장·선별, `PEST_CONTROL` 방제, `MACHINE` 농기계·드론 작업, `LIVESTOCK_CARE` 가축 관리, `FACILITY` 시설 작업, `ETC` 기타 |
| REPORT_REASON | `NO_SHOW` 노쇼, `UNPAID` 임금 미지급, `ABUSE` 폭언, `FAKE_POST` 허위 공고, `BAD_POST` 부적절한 글, `ETC` 기타 |

옛 작물 코드(V1이 넣었고 V28이 `use_yn = 'N'`으로 바꾼다. 행은 지우지 않는다): `APPLE` 사과, `PEAR` 배, `TANGERINE` 감귤, `STRAWBERRY` 딸기, `PEPPER` 고추, `CABBAGE` 배추, `GARLIC` 마늘, `ONION` 양파, `RICE` 벼. V28은 옛 코드를 쓰던 공고를 아래 표대로 옮기고 `work_detail`에 옛 코드 이름을 넣는다(예: `APPLE` 공고는 `FRUIT`, 세부 작업 "사과").

| 옛 코드 | 옮길 분류 |
|---|---|
| `APPLE`, `PEAR`, `TANGERINE` | `FRUIT` |
| `STRAWBERRY`, `PEPPER`, `CABBAGE`, `GARLIC`, `ONION` | `VEGETABLE` |
| `RICE` | `GRAIN` |

데모 시드와 E2E 시드의 공고는 새 분류 코드와 세부 작업을 쓴다.
