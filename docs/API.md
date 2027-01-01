# API 명세

## 공통
- 기본 경로 `/api`. 요청·응답은 JSON (파일 업로드만 multipart). 필드명은 camelCase.
- 날짜 `YYYY-MM-DD`, 시각 `HH:mm`, 일시는 ISO-8601 `+09:00` (예: `2026-12-07T09:30:00+09:00`). 금액은 원 단위 정수.
- 인증: 세션 쿠키(HttpOnly). 유휴 만료 시간과 쿠키 속성은 [ARCHITECTURE](ARCHITECTURE.md) "설정값". 만료되면 401. 변경 요청(POST, PUT, PATCH, DELETE)은 `XSRF-TOKEN` 쿠키 값을 `X-XSRF-TOKEN` 헤더에 넣어야 한다. `GET /api/auth/csrf`는 쿠키를 발급하는 용도다.
- 모든 요청에 `X-Request-Id`를 받거나 서버가 만들어 응답 헤더로 돌려주고, 로그에 남긴다(형식은 [ARCHITECTURE](ARCHITECTURE.md) "설정값"). 응답 헤더는 backend가 만든 응답에만 붙고 nginx·HTTP 파서가 만든 응답에는 없다. 로그에 비밀번호·전화번호는 남기지 않는다.
- 권한 표기: 공개 누구나 / 회원 로그인한 일반회원(USER) / 구인자 그 공고의 작성자 / 지원자 그 지원의 작업자 / 관리자
- 공개 엔드포인트는 아래가 전부다: `GET /api/jobs`, `GET /api/jobs/{id}`(숫자 id), `GET /api/jobs/{id}/questions`(숫자 id), `GET /api/files/{id}`(숫자 id), `GET /api/files/{id}/thumbnail`(숫자 id), `GET /api/codes/**`, `GET /api/auth/csrf`, `POST /api/auth/signup`, `POST /api/auth/login`, `POST /api/auth/password-reset-request`, `POST /api/auth/logout`(세션이 없어도 204), actuator health. 나머지는 모두 로그인이 필요하고 `/api/admin/**`는 관리자만 호출한다. (`GET /api/jobs/mine`은 공개가 아니다.)
- 권한 표기 "회원·관리자"는 로그인한 USER와 ADMIN이 모두 호출한다(구직 글 검색·상세). "구직자"는 그 제안을 받은 회원(`job_offer.worker_id`), "작성자"는 그 구직 글을 쓴 회원이다.
- 역할 분리: "회원" 권한 API는 USER 역할만 호출할 수 있다. 관리자(ADMIN)가 호출하면 403 FORBIDDEN이다 (관리자는 공고 등록·지원·평가·신고를 하지 않는다). 관리자도 호출할 수 있는 회원 API는 `GET·PATCH /api/members/me`, `PATCH /api/members/me/password`뿐이다.
- 목록: `page`, `size`를 받아 `PageResponse<T>`로 돌려준다. 값, 범위 밖 처리, 0건일 때의 `totalPages`는 REQUIREMENTS 6절.
- 커서 목록: 공고 검색과 구직 글 검색은 `cursor`, `size`를 받아 `CursorPage<T>`로 돌려준다. `nextCursor`가 null이면 끝이다. 커서는 마지막 행의 정렬 값과 id(거리순은 다음 위치)를 담은 불투명한 문자열이고 서명하지 않는다. 공고 검색의 `totalElements`는 첫 쪽에서만 1,000까지 세고 1,000이면 `totalCapped`가 true다. 기준 위치 없이 검색 조건이 하나라도 있으면 공고 검색은 한 요청이 정렬 순서로 OPEN 공고 20,000건까지만 살핀다. 조건이 있는 구직 글 검색도 최신순으로 OPEN 구직 글 20,000건까지만 살핀다. 남았으면 `content`가 `size`보다 적거나 비어도 `nextCursor`가 있고, 그 커서는 마지막으로 살핀 글을 가리킨다. 이때 공고 검색의 `totalElements`는 살핀 범위의 건수이고 `totalCapped`가 true다. 다음 쪽에서는 둘 다 null이다.
- 목록 정렬: 이 문서의 "최신순"은 `created_at DESC, id DESC`다(배치 실행 목록은 Spring Batch 실행 id 내림차순. 관리자 차단 목록과, `status` 조건이 없는 관리자 공고·구직 글·신고 목록은 `id DESC`). 다른 정렬도 마지막 키를 id로 두어 순서를 고정하고 방향은 앞 키와 같다(예: `wageDesc`는 `daily_wage DESC, id DESC`, `workDateAsc`는 `first_work_date ASC, id ASC`, 지원 시각 오름차순은 `applied_at ASC, id ASC`). id가 없는 공통코드의 sort_order 순은 `sort_order ASC, code ASC`다.
- PATCH 본문(`PATCH /api/members/me`, `PATCH /api/admin/members/{id}`, `PATCH /api/admin/codes/{groupCode}/{code}`): 요청에 없는 필드는 그대로 둔다. 값이 명시적 `null`이면 NULL을 허용하는 필드(`phone`, `regionCode`)를 지운다. NULL을 허용하지 않는 필드(`name`, `codeName`, `sortOrder`, `useYn`)에 `null`을 주면 400 INVALID_INPUT(field는 그 필드)이다. 빈 본문 `{}`(관리자 회원 수정은 `reason`만 있는 본문)은 아무것도 바꾸지 않고 200으로 현재 값을 돌려준다. 값이 모두 지금과 같을 때도 같다. 바뀐 필드가 없으면 `member_history`를 남기지 않는다. 빈 본문·변경 없음의 200은 그 엔드포인트의 409 판정 뒤다(아래 "판정 순서" 6). 그래서 탈퇴 회원에 대한 관리자 수정, REPORT_REASON 그룹 코드 수정, 잠근 뒤 본인이 ACTIVE가 아닌 내 정보 수정은 빈 본문이어도 409 INVALID_STATE다. 생성과 수정의 요청 DTO는 나눈다(`CodeCreateRequest`, `CodeUpdateRequest`). 공고 PATCH(`PATCH /api/jobs/{id}`)는 빈 본문만 다르다: 빈 본문 `{}`는 400 INVALID_INPUT이다(E-04). `null` 처리는 위 규칙과 같다. `description: null`은 값을 지우고 수정으로 본다(E-04의 "필드가 있음"). `workDetail: null`도 값을 지우고 수정으로 본다. `workDetail`이 빈 문자열이거나 공백뿐이면 `null`과 같다(확정, REQUIREMENTS 6절 "세부 작업"). NULL을 허용하지 않는 공고 필드(`title`, `regionCode`, `cropCode`, `workTypeCode`, `address`, `startTime`, `endTime`, `restMinutes`, `headcount`, `dailyWage`, `hourlyWage`, `workDates`)에 `null`을 주면 400 INVALID_INPUT(field는 그 필드)이다. 판정 순서는 "공고" 규칙의 "공고 수정 판정 순서"다. 구직 글 PATCH(`PATCH /api/seeker-posts/{id}`)도 빈 본문 `{}`는 400 INVALID_INPUT이고 `null` 처리는 위 규칙과 같다(NULL 허용 필드는 `workTypeCode`, `intro`). 판정 순서는 "구직 글" 규칙의 "구직 글 수정 판정 순서"다.
- 공통코드 값 검사: 요청 본문의 공통코드 필드(`regionCode`, `cropCode`, `workTypeCode`, `reasonType`)와 통계 조회(`GET /api/admin/stats`, `GET /api/admin/stats/excel`)의 `regionCode`가 없는 코드이거나 비활성이면 400 INVALID_INPUT이고 `fieldErrors[].field`는 그 요청 필드 이름이다(`CommonCodeService#requireActive`). 목록 조회의 코드 필터(`GET /api/jobs`의 `regionCode`·`cropCode`·`workTypeCode`, `GET /api/seeker-posts`의 `regionCode`·`workTypeCode`, `GET /api/admin/reports`의 `reasonType`)는 검사하지 않는다. 공고·구직 글 검색의 코드 필터는 값을 여러 개 받는다. 같은 이름을 반복하거나(`regionCode=47&regionCode=11`) 쉼표로 이어 쓴다(`regionCode=47,11`). 한 항목 안은 OR(`IN`), 항목 사이는 AND다. 값이 없거나 빈 값만 있으면 그 항목은 조건에 쓰지 않는다. 같은 값은 한 번으로 본다. 없는 코드가 섞이면 그 값에 맞는 행이 없을 뿐이라 오류 없이 나머지 값으로 찾고, 없는 코드만 주면 0건이다. 구직 글의 `workTypeCode`는 이전과 같이 `workTypeCode`가 null인 글(작업 종류 무관)도 함께 찾는다. 관리자 회원 목록·회원 엑셀의 `gradeCode` 필터도 `grade_policy` 검사를 하지 않는다. 판정 순서 4)의 `grade_policy` 코드 검사는 요청 본문의 gradeCode(등급 지정)에만 한다. 없거나 비활성인 코드도 그대로 조건에 쓰고 맞는 행이 없으면 0건이다. 비활성은 코드의 `use_yn = N`이거나 그 그룹의 `use_yn = N`인 경우다. 그룹이 비활성이면 그 그룹의 코드는 모두 비활성으로 본다. 회원 응답의 `regionName` 표시는 코드나 그룹이 비활성이어도 이름을 돌려준다. 목록 조회의 선택 필터 쿼리 파라미터(`keyword`, 코드 필터, enum 필터)와 통계 조회·통계 엑셀의 `regionCode`가 빈 값이거나 공백만 있으면 값 없음과 같아 그 조건을 쓰지 않는다(page·size와 같은 규칙). 통계의 `regionCode` 공통코드 값 검사는 값이 있을 때만 한다.
- 오류: `{ code, message, fieldErrors: [{ field, message }] }`. fieldErrors가 없으면 빈 배열이다. 한 field는 fieldErrors에 한 번만 나온다. 같은 field가 여러 검증에 걸리면 필수(비어 있음) 오류 하나만 담고, 필수가 아닌 오류(형식·길이·범위)끼리는 순위가 없어 그중 하나만 담는다. 그래서 한 field에 필수가 아닌 제약을 둘 이상 둘 때는 두 제약의 문구를 같게 하거나, 한 제약으로 합친다. 이 규칙은 `@Valid` DTO와 컨트롤러 파라미터에 직접 붙인 제약 모두에 적용한다. 서로 다른 field의 요청 검증 오류는 모두 담는다(PATCH 본문을 서비스가 검증하는 `PATCH /api/members/me`도 같다). 목록 본문(`List<@Valid T>`) 요소의 오류는 field에 인덱스를 넣은 경로로 쓴다(예: `[0].name`, 본문 필드 안 목록이면 `items[0].name`, 값 목록 요소면 `workDates[0]`).
- 공통 실패 응답: 깨진 JSON과 본문 필드의 타입 불일치(정수 필드의 소수 표기 포함)는 400 INVALID_INPUT(fieldErrors 빈 배열). enum 본문 필드(예: `memberType`)에 허용하지 않는 값이 오는 것도 타입 불일치다. Boolean 필드에 `true`·`false`가 아닌 값(`"true"`, `1`), 숫자 필드에 문자열(`"5"`), enum 필드에 숫자가 오는 것도 타입 불일치다. 숫자·날짜·시간·Boolean 필드의 빈 문자열 `""`과 공백만 있는 문자열은 null과 같다. 값이 없거나 null인 것은 요청 검증이라 field가 그 필드 이름이다. 쿼리·경로 변수 타입 불일치와 필수 파라미터 누락은 400 INVALID_INPUT(field는 파라미터 이름). 없는 `/api/` 경로는 URL 역할 규칙을 먼저 적용한다. 규칙을 통과하면 404 NOT_FOUND, 비로그인이면 401 UNAUTHORIZED, 역할이 맞지 않으면 403 FORBIDDEN이다(공개 패턴 `GET /api/codes/**` 아래는 비로그인도 404). 허용하지 않는 메서드는 405 METHOD_NOT_ALLOWED(`Allow` 헤더 포함, 인증·역할 검사 뒤). 지원하지 않는 Content-Type은 415 UNSUPPORTED_MEDIA_TYPE. `/api/` 밖의 거부(denyAll) 경로([ARCHITECTURE](ARCHITECTURE.md) "접근 규칙")는 비로그인이면 401 UNAUTHORIZED, 로그인했으면 403 FORBIDDEN이다. 응답은 다른 401·403과 같은 공통 오류 JSON이다. HEAD는 공개 GET 경로([ARCHITECTURE](ARCHITECTURE.md) "접근 규칙"의 공개 행)에서 GET과 같이 허용하고 GET과 같은 상태·헤더를 본문 없이 준다. 그 밖의 경로의 HEAD는 메서드를 가리지 않는 규칙(`/api/**` 일반회원, `/api/admin/**` 관리자, 그 밖은 거부)만 받는다. 처리 순서와 책임 계층은 [ARCHITECTURE](ARCHITECTURE.md) "계층별 보안 책임".
- 공고를 거쳐 당사자를 판정하는 API(구인자 권한 API, 지원자·구인자 권한 API)의 403과 404 구분은 "지원 · 근무" 규칙의 "당사자 권한 판정"이다.
- 아래 표의 "오류"에는 그 엔드포인트 고유의 오류만 적는다. 400 INVALID_INPUT(요청 검증), 401 UNAUTHORIZED(권한이 회원 이상인 경우), 403 FORBIDDEN(역할 또는 소유자 불일치), 404 NOT_FOUND(대상 없음)는 모든 엔드포인트에 적용되므로 생략한다.
- 판정 순서: 판정 순서를 따로 적지 않은 엔드포인트는 이 순서로 판정하고 처음 걸린 오류 하나만 돌려준다. 1) 요청 검증(MVC, REQUIREMENTS 6절 형식·길이·필수·범위) 400 INVALID_INPUT. `dailyWage`의 1,000원 단위, 목록 `sort` 허용 목록(field sort. 공고 검색의 `distanceAsc`와 lat·lng 조합 포함), 공고 검색 기준 위치의 lat·lng 짝과 범위, `radiusKm` 허용 목록, 기간의 앞뒤 관계와 최대 일수(field dateTo 또는 to)도 이 단계다 → 2) 대상 없음 404 NOT_FOUND → 3) 소유자 불일치 403 FORBIDDEN → 4) 서비스 입력 검사(오늘 기준 날짜 규칙과 작업일 목록의 E-08, 공통코드 값 검사, `grade_policy` 코드) 400 INVALID_INPUT. 작업일 목록(`workDates`)의 E-08 검사는 등록·수정 모두 MVC가 아니라 이 단계(수정은 "공고 수정 판정 순서" 6단계)에서 한다. 이 단계 안에서는 날짜 규칙(`workDates` E-08의 날짜 범위·개수·중복, `lockedUntil`, `targetDate`) → 공고의 근무 시간과 하루 급여(endTime, restMinutes, hourlyWage 순) → 공통코드 값 검사(regionCode, cropCode, workTypeCode 순) → `grade_policy` 코드(gradeCode) 순서로 보고, 처음 걸린 필드 하나만 fieldErrors에 담는다. 공고 수정 6단계도 같다 → 5) 상태 규칙 409 → 6) PATCH의 빈 본문·변경 없음이면 200으로 현재 값을 돌려준다(공고 PATCH의 빈 본문은 400이고 "공고 수정 판정 순서"다). 판정 순서를 적은 엔드포인트(로그인, 탈퇴, 비밀번호 변경, 공고 수정, 사진 업로드·삭제, 문의 등록·삭제·답변, 지원, 수락, 출근 체크, 출근 신고, 노쇼 이의, 이의 판정, 평가, 신고 접수, 지급 완료, 구직 글 등록·수정·마감)는 그 순서를 따른다.
- 응답 코드: 조회·수정·상태 변경 200, 생성 201, 본문 없는 응답(삭제, 로그아웃, 비밀번호 변경, 탈퇴, 재설정 요청 접수·무시) 204.
- Swagger UI(springdoc)가 같은 내용을 제공한다. 프론트 타입은 백엔드 테스트가 MockMvc로 내보내 커밋한 `frontend/src/api/openapi.json`에서 생성한다. 이 문서가 설계, `openapi.json`이 구현 결과다.

### 오류 코드
계층: 엣지(nginx), 필터(Spring Security), MVC(`@RestControllerAdvice`), 서비스.

`message`는 아래 "기본 message" 열의 문구다. 서비스가 상황을 더 구체적으로 알릴 때만 다른 문구를 쓴다(아래 "예시"의 DUPLICATE, INVALID_STATE). `fieldErrors[].message`는 항목별 사유다.

| HTTP | code | 상황 | 계층 | 기본 message |
|---|---|---|---|---|
| 400 | INVALID_INPUT | 입력값 검증 실패(`fieldErrors`에 항목별 사유), 깨진 JSON, 타입 불일치, 필수 파라미터 누락, 인코딩이 깨졌거나 1,000개를 넘는 매개변수(`fieldErrors` 빈 배열) / 방화벽 거절, 허용하지 않는 Host(`fieldErrors` 빈 배열) | MVC, 서비스 / 필터 | 입력값이 올바르지 않습니다. |
| 400 | FILE_INVALID | 사진 형식(REQUIREMENTS 6절)이 아님(확장자 또는 시그니처), 빈 파일, 원본 파일 이름 길이 초과(REQUIREMENTS 6절), 공고당 장수 초과(REQUIREMENTS 6절) | 서비스 | 올릴 수 없는 파일입니다. 형식과 장수를 확인하세요. |
| 401 | UNAUTHORIZED | 로그인 필요, 세션 만료 / 로그인 이메일·비밀번호 불일치 | 필터 / 서비스 | 로그인이 필요합니다. / 이메일 또는 비밀번호가 올바르지 않습니다. |
| 401 | OTP_REQUIRED | 인증 앱을 등록한 관리자가 맞는 비밀번호로 로그인했지만 `otp`가 없음 (MEM-13) | 서비스 | 인증 앱에 표시된 6자리 인증번호를 입력하세요. |
| 401 | OTP_INVALID | 관리자 로그인의 인증번호가 틀리거나 이미 쓴 번호 (MEM-13) | 서비스 | 인증번호가 올바르지 않습니다. 인증 앱의 현재 번호를 입력하세요. |
| 403 | FORBIDDEN | 역할 불일치, 접근 기록을 남기는 조회가 같은 출처가 아님 / 본인 데이터 아님 | 필터 / 서비스 | 접근 권한이 없습니다. |
| 403 | CSRF_INVALID | CSRF 토큰 없음·불일치. 프론트는 `GET /api/auth/csrf` 후 한 번 다시 보낸다 | 필터 | 보안 토큰이 없거나 맞지 않습니다. 토큰을 다시 받아 요청하세요. |
| 403 | ACCOUNT_SUSPENDED | 정지된 회원의 로그인 (비밀번호가 맞을 때만 알려줌) | 서비스 | 정지된 계정입니다. 관리자에게 문의하세요. |
| 403 | TEMPORARY_PASSWORD_EXPIRED | 발급 뒤 24시간이 지난 임시 비밀번호로 로그인 (비밀번호가 맞고 정지가 아닐 때만 알려줌, MEM-11) | 서비스 | 임시 비밀번호가 만료되었습니다. 비밀번호 재설정을 다시 요청하세요. |
| 403 | PASSWORD_CHANGE_REQUIRED | 비밀번호를 바꿔야 하는 세션(임시 비밀번호, 부트스트랩 관리자)이 허용 목록("인증 · 회원"의 비밀번호 변경 강제) 밖을 호출 (MEM-11) | 필터 | 비밀번호를 바꾼 뒤 이용할 수 있습니다. |
| 403 | OTP_SETUP_REQUIRED | 인증 앱을 등록해야 하는 관리자 세션이 허용 목록("인증 · 회원"의 인증 앱 등록 강제) 밖을 호출 (MEM-13) | 필터 | 인증 앱을 등록한 뒤 이용할 수 있습니다. |
| 404 | NOT_FOUND | 대상 없음 (조회할 수 없는 상태의 공고 포함), 없는 `/api/` 경로 | 서비스, MVC | 대상을 찾을 수 없습니다. |
| 405 | METHOD_NOT_ALLOWED | 경로는 있으나 허용하지 않는 메서드 | MVC | 허용하지 않는 요청 방식입니다. |
| 409 | INVALID_STATE | 현재 상태에서 할 수 없는 처리 | 서비스 | 현재 상태에서는 처리할 수 없습니다. |
| 409 | CONFLICT_RETRY | 교착 또는 잠금 대기 초과(`DeadlockLoserDataAccessException`, `CannotAcquireLockException`). 지원(`POST /api/jobs/{id}/applications`), 지원 수락(`POST /api/applications/{id}/accept`), 지원 취소(`POST /api/applications/{id}/cancel`), 제안 수락(`POST /api/offers/{id}/accept`)이 교착이면 서버가 한 번 다시 실행하고, 또 교착이면 이 오류다. 그 밖에는 서버가 다시 실행하지 않는다. 로그인·비밀번호 변경·탈퇴에서 비밀번호를 확인하는 사이 비밀번호가 바뀜 | MVC, 서비스 | 잠시 후 다시 시도하세요. |
| 409 | ACCEPT_CANCEL_LIMIT | 구인자의 수락 취소가 한 공고의 한도에 이름(REQUIREMENTS 6절 "구인자 수락 취소 한도") | 서비스 | 이 공고에서 최근 수락을 여러 번 취소해 더 취소할 수 없습니다. 출근하지 않은 작업자는 노쇼로 처리하세요. |
| 409 | ATTENDANCE_UNCHECKED | 출근을 처리하지 않은 근무가 있어 수락된 지원이나 공고를 취소할 수 없음(REQUIREMENTS E-16) | 서비스 | 출근을 처리하지 않은 근무가 있어 취소할 수 없습니다. 출근으로 처리한 뒤 취소하세요. 노쇼로 처리하면 이의 기한까지 취소할 수 없습니다. |
| 409 | ATTENDANCE_AWAITING_POSTER | 구인자가 지난 근무의 출근을 처리하지 않아 작업자가 수락된 지원을 취소할 수 없음(REQUIREMENTS E-16) | 서비스 | 구인자가 지난 근무의 출근을 처리하지 않아 취소할 수 없습니다. 구인자가 처리한 뒤 취소하세요. |
| 409 | HEADCOUNT_FULL | 모집 인원 마감 | 서비스 | 모집 인원이 마감되었습니다. |
| 409 | SCHEDULE_CONFLICT | 작업자의 날짜 중복 | 서비스 | 작업자가 같은 날짜에 이미 수락된 근무가 있습니다. |
| 409 | DUPLICATE | 이메일 중복, 진행 중인 지원 중복, 중복 평가, 처리 전 중복 신고, 공통코드 중복, 진행 중 구직 글 중복, 같은 공고·구직자의 OFFERED 제안 중복(message는 "구직 글"·"일 제안" 판정 순서) | 서비스 | 이미 처리된 요청입니다. |
| 409 | BLOCKED | 차단 관계인 구인자의 공고에 지원 또는 문의, 차단 관계인 회원에게 일 제안(message는 "일 제안" 판정 순서) | 서비스 | 차단 관계인 회원의 공고에는 지원할 수 없습니다. (문의 등록은 서비스가 "차단 관계인 회원의 공고에는 문의할 수 없습니다."를 message로 넘긴다) |
| 409 | WITHDRAW_BLOCKED | 진행 중인 건이 있어 탈퇴 불가 | 서비스 | 진행 중인 공고, 근무, 지급하지 않은 정산이 있어 탈퇴할 수 없습니다. |
| 409 | REVIEW_WINDOW_CLOSED | 평가 기간(REQUIREMENTS E-07) 경과 | 서비스 | 평가 기간이 지났습니다. |
| 409 | PHOTO_QUOTA | 그 회원이 올린 사진의 합과 올릴 사진이 회원당 한도를 넘음(REQUIREMENTS 6절 "회원별 사진 총용량") | 사진 업로드 | 회원당 사진 용량을 넘었습니다. 모집 중인 공고의 사진을 지운 뒤 다시 올리세요. |
| 409 | TOO_MANY_ROWS | 엑셀 대상이 한도(REQUIREMENTS 6절) 초과. 조건을 좁혀야 함 | 서비스 | 엑셀 행 수 한도를 넘었습니다. 조건을 좁혀 다시 요청하세요. |
| 413 | PAYLOAD_TOO_LARGE | 파일당 크기 초과 / 요청 전체 크기 초과 | MVC / 엣지 | MVC: 요청이 너무 큽니다. 파일은 {파일당 한도} 이하, 요청 전체는 {요청 전체 한도} 이하여야 합니다. (한도는 multipart 설정 객체에서 만든다. 무제한(-1)인 한도의 절은 뺀다). 엣지: 요청이 너무 큽니다. 파일 크기를 줄이세요. (숫자 없음). 화면 문구는 code로 고른다 |
| 415 | UNSUPPORTED_MEDIA_TYPE | 지원하지 않는 Content-Type | MVC | 지원하지 않는 요청 형식입니다. |
| 423 | LOGIN_LOCKED | 같은 이메일과 IP의 연속 로그인 실패로 잠금 (MEM-09, P2) | 서비스 | 로그인 실패가 많아 잠겼습니다. 잠시 후 다시 시도하세요. |
| 423 | PASSWORD_LOCKED | 비밀번호 변경·탈퇴에서 같은 회원과 IP가 현재 비밀번호를 연속으로 틀려 잠금 (MEM-03, MEM-04) | 서비스 | 현재 비밀번호를 여러 번 틀려 잠겼습니다. 잠시 후 다시 시도하세요. |
| 429 | DAILY_LIMIT | 그 회원이 오늘 등록한 공고·구직 글·문의가 하루 한도에 이름(REQUIREMENTS 6절 "회원별 하루 등록 수"). 한 공고의 지원이나 제안이 REQUIREMENTS 6절 "공고별 하루 지원·제안 횟수"에 이름(message는 각 판정 순서). `Retry-After`는 보내지 않는다 | 서비스 | 오늘 등록할 수 있는 수를 넘었습니다. 내일 다시 등록하세요. |
| 429 | SIGNUP_LIMIT | 한 IP의 오늘 가입이 하루 한도에 이름(REQUIREMENTS 6절 "IP별 하루 가입 수"). `Retry-After`는 보내지 않는다 | 서비스 | 이 네트워크에서 오늘 가입할 수 있는 수를 넘었습니다. 내일 다시 가입하세요. |
| 429 | TOO_MANY_UPLOADS | 그 회원이 동시에 처리하는 사진 업로드가 2건을 넘음("공고" 사진 업로드 판정 순서). `Retry-After`는 보내지 않는다 | 사진 업로드 | 이미 처리 중인 사진 업로드가 있습니다. 끝난 뒤 다시 올리세요. |
| 429 | TOO_MANY_REQUESTS | 한 IP가 동시에 처리하는 요청이 한도를 넘음, 또는 로그인, 가입, 비밀번호 변경, 탈퇴, 비밀번호 재설정 요청을 정한 속도([ARCHITECTURE](ARCHITECTURE.md) "설정값")보다 자주 보냄. nginx가 만들고 backend에는 오지 않는다. `Retry-After`는 보내지 않는다 | 엣지 | 요청이 너무 잦습니다. 잠시 후 다시 시도하세요. |
| 500 | INTERNAL_ERROR | 처리하지 못한 서버 오류. 내부 정보를 넣지 않는다 | MVC | 일시적인 오류입니다. 잠시 후 다시 시도하세요. (고정 문구) |
| 503 | SERVICE_UNAVAILABLE | backend가 응답하지 않음 (502·503·504·연결 실패를 nginx가 이 형식으로 바꾼다). 동시에 처리하는 사진 업로드가 전체 20건을 넘거나 업로드 디렉터리의 남은 공간이 1GB보다 적음("공고" 사진 업로드 판정 순서). DB 커넥션을 5초 안에 얻지 못함. 비밀번호 해시 계산의 자리가 없거나 차례를 정한 시간 안에 얻지 못함(로그인, 가입, 비밀번호 변경, 탈퇴, 관리자의 회원 등록과 임시 비밀번호 발급. 자리는 로그인, 가입, 나머지 작업이 따로 쓴다. [ARCHITECTURE](ARCHITECTURE.md) "설정값") | 엣지, 사진 업로드, MVC, 서비스 | 서비스를 잠시 사용할 수 없습니다. 잠시 후 다시 시도하세요. |

## 공통 DTO
`?`는 값이 없을 수 있음(null). 코드 필드는 `xxxCode`, 코드 이름은 `xxxName`.
평균 평점(`avgRating`, `posterAvgRating`)과 매칭률(`matchRate`)은 소수 둘째 자리에서 HALF_UP 반올림해 소수 첫째 자리로 돌려준다. 평균 평점은 작업자·구인자로 받은 평가를 합친 값이고 평가가 없으면 null이다. 최근 90일과 완료 건수의 기준은 REQUIREMENTS 3절 "산정 기준"과 날짜 규칙이다.

```ts
PageResponse<T> { content: T[]; page: int; size: int; totalElements: long; totalPages: int }
CursorPage<T> { content: T[]; nextCursor: string | null }
CountedCursorPage<T> { content: T[]; nextCursor: string | null; totalElements: long | null; totalCapped: boolean | null }

CsrfTokenInfo { token; headerName }   // GET /api/auth/csrf. token은 XSRF-TOKEN 쿠키와 같은 원값

MemberMe {
  id; email; name; phone?; regionCode?; regionName?;   // phone은 없을 수 있다(부트스트랩 관리자, 본인·관리자가 비움, 탈퇴)
  memberType: 'USER'|'ADMIN'; status: 'ACTIVE'|'SUSPENDED'|'WITHDRAWN';
  gradeCode?; gradeName?;            // 관리자는 null
  gradeLockedUntil?: date; createdAt: datetime
  passwordChangeRequired: boolean   // 임시 비밀번호, 관리자가 회원 등록에서 정한 비밀번호, 부트스트랩 관리자의 첫 비밀번호면 true. 바꾸기 전에는 허용 목록 밖이 403 PASSWORD_CHANGE_REQUIRED다
  otpSetupRequired: boolean         // `farmlink.admin.otp-required`가 참이고 인증 앱을 등록하지 않은 관리자면 true. 등록하기 전에는 허용 목록 밖이 403 OTP_SETUP_REQUIRED다
}

MemberProfile {                       // 다른 회원에게 보이는 요약. 전화번호·이메일 없음. 연락처는 ApplicationItem에서만 E-17 조건으로 보인다
  id; name;                           // 늘 가린 이름(REQUIREMENTS E-44, 6절 "가리기"). 탈퇴 회원은 '탈퇴회원'
  gradeCode; gradeName;
  avgRating?: number; reviewCount: int;
  completedCount: int;                // 작업자 COMPLETED + 구인자 COMPLETED(완료 지원 1건 이상)
  noShowCount90d: int                 // 최근 90일 attendance=NO_SHOW 날수 (자동 출근 ATTENDED는 포함하지 않음)
}

GradeHistoryItem { id; beforeGrade; afterGrade; changeType: 'AUTO'|'MANUAL'; reason?; lockedUntil?: date; createdAt }

MemberHistoryItem { id; adminId; adminName; action: 'CREATE'|'UPDATE'|'SUSPEND'|'RESUME'|'WITHDRAW'|'GRADE'|'PASSWORD_RESET'|'RESET_DISMISS'; changes?: object; reason; createdAt }   // changes 형식은 ERD member_history. name·email·phone의 before·after는 가린 값이다(REQUIREMENTS E-40)

TemporaryPassword { temporaryPassword }   // POST /api/admin/members/{id}/reset-password 응답. 이 응답에서만 평문으로 준다

OtpSetup { secret; otpauthUri }   // POST /api/admin/otp 응답. secret은 Base32 설정 키(32자), otpauthUri는 인증 앱이 여는 `otpauth://totp/...` 주소다

MemberAdminDetail extends MemberMe {   // MemberMe의 passwordChangeRequired, otpSetupRequired는 없다. name, email, phone은 GET /api/admin/members/{id}에서만 전체 값이고 관리자 목록·쓰기 응답에서는 가린 값이다(REQUIREMENTS E-40, 6절 "가리기")
  withdrawnAt?: datetime;
  passwordResetRequestedAt?: datetime;                      // 비밀번호 재설정 요청 시각(MEM-12). 요청이 없으면 null
  termsAgreedAt?: datetime; privacyAgreedAt?: datetime;     // 가입 동의 시각(MEM-10). 관리자 등록·부트스트랩·시드 회원은 null
  loginFailCount: int; loginLockedUntil?: datetime;         // P2. backend 메모리의 로그인 실패 계수에서 읽는다. loginFailCount는 잠기지 않은 IP 중 가장 많은 실패 수, loginLockedUntil은 잠긴 IP 중 가장 늦은 해제 시각이다. backend를 다시 띄우면 0과 null이다
  otpFailCount: int; otpLockedUntil?: datetime;             // 관리자의 인증번호 실패 횟수와 잠금 해제 시각. 잠기면 횟수는 0이다. 일반회원은 0과 null이고, backend를 다시 띄워도 0과 null이다
  activity?: {                                             // 상세(`GET /api/admin/members/{id}`)에서만 채운다. 관리자 목록에서는 null이다
    postedCount: int; openPostCount: int;                    // 구인. postedCount는 그 회원이 등록해 남아 있는 공고 수(상태 무관, 삭제된 공고는 행이 없어 빠진다). openPostCount는 `status`가 OPEN인 공고 수이고 임시로 가려진 OPEN 공고도 센다(임시 가림은 상태가 아니다)
    closedPostCount: int; acceptedAsPosterCount: int;        // 구인 쪽 탈퇴 막힘 이유(MEM-05). closedPostCount는 `status`가 CLOSED인 공고 수, acceptedAsPosterCount는 그 회원의 공고(상태 무관, 내린 공고 포함)에 있는 ACCEPTED 지원 수다
    completedAsPoster: int; unpaidSettlementAsPosterCount: int; unpaidSettlementAsPosterAmount: long;   // UNPAID 정산 amount 합. 건당 amount는 int지만 합은 int 범위를 넘을 수 있다
    appliedCount: int; acceptedWorkCount: int;               // 구직. appliedCount는 그 회원이 작업자로 낸 지원 전체 수(상태 무관), acceptedWorkCount는 ACCEPTED 진행 중 지원 수
    completedAsWorker: int; noShowDays90d: int;
    unpaidSettlementAsWorkerCount: int; unpaidSettlementAsWorkerAmount: long;   // 작업자로서 받을 UNPAID 정산. 탈퇴를 막지 않고 관리자의 탈퇴 처리 화면이 알린다(MEM-05)
    avgRating?: number; reviewCount: int;
    reportsReceivedCount: int; reportsFiledCount: int; activeBlockCount: int   // 두 신고 수는 그 회원이 받은·낸 신고 전체 수(상태 무관)
  }
}

JobSummary {                          // 목록 항목
  id; title; regionCode; regionName; cropCode; cropName; workTypeCode; workTypeName;   // cropCode는 품목 분류다
  workDetail?: string;                // 세부 작업. 적지 않은 공고는 null
  firstWorkDate: date; lastWorkDate: date; workDayCount: int;
  dailyWage: int;                     // 하루 급여. 시급 공고는 서버가 계산한 값이다
  hourlyWage?: int;                   // 시급. 일당 공고는 null
  startTime: 'HH:mm'; endTime?: 'HH:mm'; restMinutes: int; workMinutes?: int;   // endTime과 workMinutes(하루 근무 시간, 분)는 끝나는 시간이 없는 공고에서 null
  remainingOnDate?: int;              // GET /api/jobs에서 dateFrom과 dateTo가 같을 때 그 날짜의 남은 자리. 그 외 null
  dateSlots?: [{ workDate: date; acceptedCount: int; remaining: int; pendingCount: int }]; pendingCount?: int; nextResponseDeadline?: date;   // GET /api/jobs/mine에서만 채운다. 그 외 null. 두 pendingCount는 답할 APPLIED 지원 수(대기 지원은 빼고, 날짜별 값은 그 날짜를 고른 지원), nextResponseDeadline은 그중 가장 빠른 응답 기한이고 답할 지원이 없으면 null (REQUIREMENTS E-27, E-31)
  headcount: int; remainingHeadcount: int;   // headcount는 작업일마다 필요한 인원. remainingHeadcount는 날짜별 남은 인원(headcount - 그날 수락 인원) 중 가장 큰 값이다. 0이면 모든 날짜가 찼다
  status: 'OPEN'|'CLOSED'|'COMPLETED'|'CANCELED'|'HIDDEN';
  posterId; posterName; posterGradeCode; posterAvgRating?: number;   // review 읽기 조인, 평가 없으면 null. 비로그인에게 posterName은 가린 이름이다(REQUIREMENTS E-44)
  createdAt: datetime;
  distanceKm?: number;                // GET /api/jobs에서 기준 위치(lat·lng)를 줬을 때만 채운다(그 외 null). 기준 위치와의 구면 거리(km, 소수 첫째 자리). E-30
  editable?: boolean;                 // GET /api/jobs/mine에서만 채운다(그 외 null). 서버 계산: status가 OPEN이면 true (E-04)
  deletable?: boolean                 // GET /api/jobs/mine에서만 채운다(그 외 null). 서버 계산: E-13 삭제 조건을 만족하면 true
  hiddenReason?: string;              // status가 HIDDEN일 때만. 구인자(GET /api/jobs/mine)·관리자(GET /api/admin/jobs)에게만 채운다. 그 외 null
  blindedAt?: datetime                // 임시로 가려진 시각(REQUIREMENTS E-33). 가려지지 않았으면 null. 조회할 수 있는 누구에게나 같은 값이다
}

MyOpenDates {                         // 작업자 찾기에서 구직 글 검색의 availableOn에 넣는 날짜
  jobPostId?: long; jobTitle?: string; dates: date[]   // 오름차순. 맞는 공고가 없으면 앞의 둘은 null, dates는 빈 배열
}

JobFileItem { id; originalName; contentType; sizeBytes: long }   // 비로그인에게 originalName은 "사진"이다(E-44)

JobDetail extends JobSummary {   // JobSummary의 distanceKm, remainingOnDate, pendingCount, nextResponseDeadline은 없다. 비로그인에게 title, workDetail, description은 이름과 번지를 가린 글이다(E-44)
  address; latitude?: number; longitude?: number;   // 좌표는 이 기능 전에 올린 공고와 비로그인 응답에서 null (E-30, E-44). 둘은 함께 있거나 함께 없다. 비로그인에게 address는 시군구까지만 준다
  description?;
  workDates: date[];                  // 오름차순
  dateSlots: [{ workDate: date; acceptedCount: int; remaining: int; pendingCount?: int }];   // 작업일마다 한 항목, workDates와 같은 순서. remaining = headcount - acceptedCount (REQUIREMENTS E-27). 비로그인도 받는다. pendingCount는 작성자에게만 준다. 그 날짜를 고른 답할 APPLIED 지원 수이고 그 외 조회자는 null
  files: JobFileItem[];
  poster: { id; name; gradeCode; avgRating?; completedCount: int };   // 비로그인도 보이는 요약. 비로그인에게 name은 가린 이름이다(E-44). 별도 프로필 호출 없이 이 값으로 화면을 그린다
  cancelReason?;                      // 구인자·관리자에게만. hiddenReason은 JobSummary
  myApplication?: { id; status; workDates: date[] };   // 로그인한 USER 본인의 가장 최근 지원. 없거나 비로그인·관리자면 null. workDates는 그 지원이 고른 날짜(오름차순)
  hasActiveApplications?: boolean     // 구인자·관리자에게만. APPLIED/ACCEPTED 지원이 있는지 (수정 화면에서 제한 항목 비활성화에 쓴다). 그 외에는 null
  weather: WeatherDay[]               // 작업일 중 예보가 저장된 날짜만, 작업일 오름차순. 좌표가 없거나 예보가 없으면 빈 배열. 비로그인도 받는다 (REQUIREMENTS E-38)
}

WeatherDay {
  workDate: date;
  tempMin?: int; tempMax?: int;       // 작업 시간대(start_time부터 8시간)의 TMP 최저·최고(℃). 값이 없으면 null
  popMax?: int;                       // 같은 시간대 강수확률 최댓값(%)
  precipitation: 'NONE'|'RAIN'|'RAIN_SNOW'|'SNOW'|'SHOWER';   // 같은 시간대에서 PTY가 0이 아닌 가장 이른 예보 시각의 값(1 RAIN, 2 RAIN_SNOW, 3 SNOW, 4 SHOWER). 없으면 NONE
  windMax?: number;                   // 같은 시간대 풍속 최댓값(m/s, 소수 한 자리)
  alerts: ('RAIN_SNOW'|'WIND'|'HEAT'|'COLD')[]   // 경보 이유. 순서는 이 나열 순서
}

JobQuestionItem {
  id; jobPostId; asker: { id; name };  // 탈퇴한 질문자는 '탈퇴회원'. 비로그인에게 asker.name은 가린 이름이다(E-44)
  content; answer?; answeredAt?: datetime; createdAt: datetime;   // 비로그인에게 content와 answer는 이름과 번지를 가린 글이다(E-44)
  deletable: boolean                  // 서버 계산(E-18). 조회자가 로그인한 USER이고 질문자 본인이며 answer가 없으면 true. 비로그인·관리자는 false
}

ApplicationItem {
  id; status: 'APPLIED'|'ACCEPTED'|'REJECTED'|'CANCELED'|'COMPLETED'|'NO_SHOW';
  canceledBy?: 'APPLICANT'|'POSTER'|'SYSTEM';
  appliedAt; decidedAt?; acceptedAt?; canceledAt?; finishedAt?: datetime;
  responseDeadline?: date;            // 서버 계산(REQUIREMENTS E-31). status가 APPLIED이고 대기 지원이 아닐 때만 채운다(`min(지원일 + 응답 기한 일수, 첫 작업일)`, REQUIREMENTS 6절 날짜 규칙). 대기 지원(고른 날짜 중 `accepted_count >= headcount`인 날짜가 있는 APPLIED, E-27)과 그 외 status는 null. 자리가 나거나 가득 차면 다음 응답부터 값이 바뀐다. 작업자와 구인자 모두에게 같은 값이다
  cancelReason?; rejectReason?;       // 취소·거절 사유. 작업자와 구인자 모두에게 보인다. 공고 취소로 함께 취소된 지원은 공고의 취소 사유를 복사한다. SYSTEM 취소는 없음
  workDates: date[];                  // 지원이 고른 날짜(오름차순). 수락되면 이 날짜마다 근무가 있다 (REQUIREMENTS E-27)
  job: { id; title; status; firstWorkDate; lastWorkDate; dailyWage; hourlyWage?; startTime; endTime?; restMinutes; regionName };      // 공고 요약
  todaySchedule?: ScheduleItem;       // 오늘 근무 조회(GET /api/applications/mine/today)에서만 채운다. 목록을 포함해 그 외 null
  workAddress?: string;               // 작업자 본인이고 ACCEPTED일 때만. 그 외 null
  poster?: { id; name; phone? };      // 조회자가 그 지원의 작업자일 때만(내 지원 목록, 지원 단건 조회, 지원 응답, 작업자의 지원 취소 응답). 그 외 null. phone은 E-17 조건일 때만 채운다
  applicant?: { id; name; phone?; gradeCode; avgRating?; completedCount; noShowCount90d };   // phone은 E-17 조건일 때만 채운다. 조회자가 그 공고의 구인자일 때만(지원자 목록, 지원 단건 조회, 수락·거절 응답, 구인자의 지원 취소 응답). 그 외 null. 화면은 둘 중 채워진 쪽으로 자기 역할을 판정한다
  reviewable: boolean;                // 서버 계산(E-07). 지금 내가 평가를 쓸 수 있으면 true: COMPLETED(양쪽) 또는 NO_SHOW(구인자만), 오늘이 평가 기한(REQUIREMENTS 6절 날짜 규칙) 안, 내가 아직 안 씀
  myReviewWritten: boolean            // 내가 이 지원에 평가를 썼는지
}

TodayWork {
  application?: ApplicationItem       // 오늘 근무하는 지원. todaySchedule이 채워진다. 쪽과 상태 필터에 영향을 받지 않는다
}

ScheduleItem {
  id; applicationId; workDate: date;
  attendance: 'PENDING'|'ATTENDED'|'NO_SHOW'|'DISPUTED'; checkedAt?: datetime; checkedBy?: 'POSTER'|'SYSTEM'|'ADMIN';
  noShowFrom: datetime;               // workDate + 공고 start_time. 이 시각부터 노쇼로 처리할 수 있다(REQUIREMENTS E-10). 화면은 지금과 비교해 [노쇼]를 켠다
  checkinAt?: datetime; checkinType?: 'SELF'|'CODE';   // 작업자 출근 신고(REQUIREMENTS E-20). 신고 전이면 null
  checkinCode?: string;               // 현장 확인 코드. 조회자가 그 공고의 구인자이고 오늘 = workDate이고 attendance PENDING이고 checkinType이 CODE가 아닐 때만 채운다. 그 외 null(작업자·관리자에게는 항상 null)
  checkinAvailable: boolean;          // 서버 계산(E-20). 조회자가 그 근무의 작업자이고 지원 ACCEPTED, attendance PENDING, 오늘 = workDate, checkinAt 없음이면 true
  codeInputAvailable: boolean;        // 서버 계산(E-20). checkinAvailable이 true이고 코드 입력 실패가 REQUIREMENTS 6절 한도 미만이면 true
  disputable: boolean;                // 서버 계산(E-21). 조회자가 그 근무의 작업자이고 이의 가능 근무면 true
  dispute?: { id; status: 'RECEIVED'|'ACCEPTED'|'DISMISSED'; reason; adminComment?; createdAt: datetime; processedAt?: datetime }   // 이 근무의 노쇼 이의. 없으면 null. 작업자·구인자·관리자 모두에게 보인다
}

AttendanceDisputeItem {
  id; scheduleId; applicationId; workDate: date;
  job: { id; title }; poster: { id; name }; worker: { id; name };
  status: 'RECEIVED'|'ACCEPTED'|'DISMISSED'; createdAt: datetime; processedAt?: datetime
}

AttendanceDisputeAdminDetail extends AttendanceDisputeItem {
  reason; startTime: time;            // 공고의 하루 작업 시작 시각
  checkinAt: datetime; checkinType: 'SELF'|'CODE'; noShowAt: datetime;   // 작업자 출근 신고와 구인자 노쇼 처리 시각(ERD attendance_dispute.no_show_at)
  schedules: ScheduleItem[];          // 그 지원의 근무 전체(작업일 오름차순). checkinCode는 null, 서버 계산 boolean은 false
  admin?: { id; name }; adminComment?
}

SettlementItem {
  id; applicationId; jobTitle; poster: { id; name }; worker: { id; name };
  dailyWage: int; hourlyWage?: int; workMinutes?: int; workDays: int; amount: int;   // hourlyWage와 workMinutes는 시급 공고만
  status: 'UNPAID'|'PAID'; paidAt?: datetime; createdAt: datetime;
}

AccessLogItem { id; adminId; adminName; action: 'MEMBER_VIEW'|'MEMBER_EXCEL'|'SETTLEMENT_EXCEL'; targetMemberId?; summary?; createdAt: datetime }   // 개인정보 값 없음(ERD admin_access_log)

ReviewItem { id; reviewerName; rating: int(1~5); comment?; createdAt }   // reviewerName은 늘 가린 이름(REQUIREMENTS E-44). 탈퇴 회원은 '탈퇴회원'

ReportItem {
  id; target: { id; name }; reasonType; reasonName; content; jobPostId?; jobTitle?; applicationId?;   // jobTitle은 jobPostId가 있을 때 공고 제목
  seekerPostId?; seekerPostTitle?;    // 구직 글 신고일 때 그 글과 제목. jobPostId와 함께 오지 않는다
  status: 'RECEIVED'|'ACCEPTED'|'DISMISSED'; adminComment?; createdAt; processedAt?   // 회원에게 target.name은 가린 이름이고 관리자에게는 전체 이름이다(REQUIREMENTS E-44). 탈퇴 회원은 '탈퇴회원'
}

ReportAdminDetail extends ReportItem {
  reporter: { id; name; status; gradeCode }; target: { id; name; status; gradeCode };
  admin?: { id; name }; blockId?: long;
  postStatus?: JobStatus|SeekerPostStatus; postHiddenReason?: string; postLastWorkDate?: date; postOwnedByTarget?: boolean; postBlindedAt?: datetime;   // postBlindedAt은 그 글이 임시로 가려진 시각이다(가려지지 않았으면 null, REQUIREMENTS E-33). jobPostId나 seekerPostId가 있을 때 그 글의 현재 상태·내린 사유. postLastWorkDate는 공고일 때만(내리기 가능 여부 판단용). postOwnedByTarget은 글의 작성자가 신고 대상이면 true(글 신고). 구인자가 자기 공고로 작업자를 신고한 거래 신고는 false다
  dealings: [{ applicationId; jobPostId; jobTitle; reporterRole: 'POSTER'|'WORKER'; status; appliedAt; noShowDays: int }];   // 두 회원 사이의 지원·근무 이력
  pastReports: [{ id; direction: 'REPORTER_TO_TARGET'|'TARGET_TO_REPORTER'; reasonType; reasonName; status; createdAt }]
}

BlockItem {
  id; memberA: { id; name }; memberB: { id; name };   // memberA는 작은 id(member_low_id), memberB는 큰 id(member_high_id)
  reportId?; reason; blockedBy: { id; name };
  createdAt; active: boolean; releasedAt?; releasedBy?: { id; name }; releaseReason?
}

SeekerPostSummary {                   // 구직 글 목록 항목
  id; title; regionCode; regionName; workTypeCode?; workTypeName?;   // workTypeCode가 null이면 작업 종류 무관
  desiredWage: int; desiredWageType: 'DAILY'|'HOURLY';   // 희망 급여와 그 방식
  matchedDates?: date[];              // 검색에 availableOn을 줬을 때 겹친 날짜(오름차순, 오늘 이후만). 그 외 null
  firstAvailableDate: date; lastAvailableDate: date; availableDayCount: int;
  status: 'OPEN'|'CLOSED'|'HIDDEN';
  inProgress: boolean;                // 서버 계산. 진행 중 구직 글(REQUIREMENTS 4.9절)이면 true
  hiddenReason?;                      // 작성자·관리자에게만. 그 외 null
  blindedAt?: datetime;               // 임시로 가려진 시각(REQUIREMENTS E-33). 가려지지 않았으면 null. 가려진 글은 작성자와 관리자만 조회한다
  seeker: { id; name; gradeCode; avgRating?; completedCount: int; noShowCount90d: int };   // MemberProfile과 같은 계산. 탈퇴 회원은 '탈퇴회원'
  createdAt: datetime
}

SeekerPostDetail extends SeekerPostSummary {
  intro?; availableDates: date[];     // 오름차순
  hiddenAt?: datetime;                // 작성자·관리자에게만. 그 외 null
  mine: boolean;                      // 조회자가 작성자면 true
  offerable: boolean                  // 서버 계산. 조회자가 USER이고 작성자가 아니며 진행 중 구직 글이면 true. 조회자의 공고 조건은 보지 않는다(제안 모달이 공고를 고른다)
}

JobOfferItem {
  id; status: 'OFFERED'|'ACCEPTED'|'DECLINED'|'CANCELED'; canceledBy?: 'POSTER'|'SYSTEM';
  message?; offeredAt: datetime; respondedAt?: datetime; canceledAt?: datetime;
  seekerPostId?; applicationId?;      // seekerPostId는 다시 부르기(REQUIREMENTS E-43)로 보낸 제안이면 null. applicationId는 ACCEPTED일 때 수락으로 만든 지원
  workDates: date[];                  // 제안한 날짜(오름차순). job.workDates는 공고의 작업일 전체다 (REQUIREMENTS E-29)
  job: { id; title; status; regionCode; regionName; firstWorkDate; lastWorkDate; workDates: date[]; dailyWage; hourlyWage?; startTime; endTime?; restMinutes; remainingHeadcount: int };
  poster?: { id; name; gradeCode; avgRating?; completedCount: int };   // 조회자가 구직자일 때만(받은 제안 목록, 구직자의 수락·거절 응답). 그 외 null
  worker?: { id; name; gradeCode; avgRating?; completedCount: int; noShowCount90d: int };   // 조회자가 구인자일 때만(공고별 보낸 제안 목록, 제안·철회 응답). 그 외 null
  acceptable: boolean                 // 서버 계산(REQUIREMENTS E-25). 조회자가 구직자이고 OFFERED이며 공고가 OPEN이고 오늘 < 첫 작업일이고 제안한 날짜마다 자리가 있으면 true. 제안한 날짜 중 가득 찬 날이 있거나(모든 날짜가 차서 CLOSED인 경우 포함) 공고가 OPEN이 아니면 false
}

FavoriteWorkerItem {                  // 다시 부르기 목록 항목 (REQUIREMENTS E-43)
  worker: { id; name; gradeCode; avgRating?; completedCount: int; noShowCount90d: int };   // MemberProfile과 같은 계산. 탈퇴 회원은 name '탈퇴회원'
  workerStatus: 'ACTIVE'|'SUSPENDED'|'WITHDRAWN';
  offerable: boolean;                 // 서버 계산. workerStatus가 ACTIVE이면 true
  togetherCount: int;                 // 조회자(구인자)의 공고에서 COMPLETED가 된 그 작업자의 지원 수
  lastWorkedOn: date;                 // 그 지원의 finished_at 날짜 중 가장 늦은 날
  favoritedAt: datetime
}

FavoriteState { eligible: boolean; favorited: boolean }   // eligible은 지금 담을 수 있는지(REQUIREMENTS E-43의 담을 수 있는 조건). 이미 담았으면 favorited가 true이고 eligible은 보지 않는다

NotificationItem {
  id; type;                           // type 값은 "알림"의 종류 표
  message;                            // 만들 때 저장한 문구
  jobPostId?; applicationId?;         // 화면 이동에 쓴다. jobPostId는 구직 글 알림과 등급 알림에서 null이다("알림"의 종류 표). applicationId를 채우는 종류는 "알림"의 종류 표
  read: boolean; createdAt: datetime
}

UnreadCount { count: int }

PushPublicKey { publicKey: string }   // VAPID 공개 키(URL 안전 Base64). 서버에 키가 없으면 빈 문자열이다(prod 외 프로필)

PushSubscriptionRequest { endpoint; p256dh; auth }   // 브라우저 `PushSubscription.toJSON()`의 endpoint와 keys. 검증은 REQUIREMENTS 6절

PushUnsubscribeRequest { endpoint }

NotificationSetting { pushEnabled: boolean; subscriptionCount: int }   // subscriptionCount는 내 구독 수(0~5. 동시 저장이면 잠시 5를 넘을 수 있다)

OutboxSummary { pending: int; sent: int; skipped: int; failed: int }

OutboxItem {
  id; notificationId; memberId; type;   // type은 알림의 종류. outbox 행에 복사한 값이라 알림 행이 지워져도 있다
  message;                              // 알림 문구. 알림 행이 지워졌으면 null
  status: 'PENDING'|'SENT'|'SKIPPED'|'FAILED';
  attemptCount: int; sendAfter: datetime; nextAttemptAt: datetime;
  lastError?; sentAt?: datetime; createdAt: datetime
}

GradeProgress {                       // 내 등급 진행도 (REQUIREMENTS E-34, GRD-09). 기준일은 오늘
  gradeCode; gradeName; gradeLockedUntil?: date;
  completedCount: int;                // 최근 1년 완료 건수 (REQUIREMENTS 3절 "등급 판정 값")
  avgRating?: number;                 // 최근 1년 평균 평점. 소수 첫째 자리(REQUIREMENTS 3절 반올림). 최근 1년에 받은 평가가 없으면 null
  penalty: int;                       // 최근 90일 감점
  current: GradeCriteria;             // 지금 등급(member.grade_code. 관리자가 지정한 등급이면 그 등급)의 기준
  next?: GradeCriteria;               // 바로 위 등급(sort_order가 하나 큰 등급)의 기준. 가장 높은 등급이면 null
  nextMet?: { completed: boolean; rating: boolean; penalty: boolean }   // next의 기준마다 지금 실적이 만족하는지. 서버가 반올림 전 값으로 판정한다(등급 산정과 같다). next의 그 기준이 null(제한 없음)이면 true, 최근 1년에 받은 평가가 없으면 rating은 true다. next가 null이면 null
}

GradeCriteria { gradeCode; gradeName; minCompleted: int; minRating?: number; maxPenalty?: int }   // grade_policy 값. NULL 기준은 null(제한 없음)

CodeItem { groupCode; code; codeName; sortOrder: int; useYn: 'Y'|'N' }

StatsRow {                            // 월 × 지역. 배열은 month 오름차순, 같은 월은 지역 sort_order 오름차순
  month: 'YYYY-MM'; regionCode; regionName;
  postedCount: int; headcountSum: int; acceptedCount: int;
  matchRate: number;                  // E-09. acceptedCount / headcountSum × 100. headcountSum=0이면 0.0. headcountSum과 acceptedCount는 인일이다(작업일별 모집 인원 합, 작업일별 수락 인원 합)
  applicationCount: int; settlementAmount: long
}

BatchExecutionItem {
  id: long; targetDate: date; status: 'STARTED'|'COMPLETED'|'FAILED';   // Spring Batch 상태를 바꿔 준다: STARTING·STARTED → STARTED, COMPLETED → COMPLETED, 그 외(FAILED, STOPPING, STOPPED, ABANDONED, UNKNOWN) → FAILED. 기동 정리 규칙과 상태별 재실행 규칙(ABANDONED·UNKNOWN 포함)은 [ARCHITECTURE](ARCHITECTURE.md) "일 배치" 실행
  startedAt: datetime; endedAt?: datetime;   // startedAt은 실행을 만든 시각(Spring Batch CREATE_TIME)이다. 시작 직후 응답에도 값이 있게 START_TIME 대신 쓴다. 두 값은 초 단위로 버린다
  steps: [{ name: 'CLOSE_RECRUITING'|'EXPIRE_APPLICATIONS'|'AUTO_ATTENDANCE'|'ATTENDANCE_NOTICE'|'COMPLETE_POSTS'|'RETRY_EXPIRE_APPLICATIONS'|'GRADE'|'STATS'|'RESTORE_BLINDED'|'REMIND_WORK'|'COLLECT_WEATHER'|'ALERT_WEATHER'|'REENCRYPT_PHONE'|'REENCRYPT_HISTORY_PHONE'|'PURGE_WITHDRAWN'|'PURGE_NOTIFICATIONS'; status: 'STARTED'|'COMPLETED'|'FAILED'; readCount: int; writeCount: int; skipCount: int }]   // skipCount는 예외가 나 건너뛴 건수다. name 순서가 실행 순서. readCount·writeCount의 정의(청크 Step과 Tasklet Step 모두)는 [ARCHITECTURE](ARCHITECTURE.md) "일 배치" 오류 처리
}
BatchFailedDates { targetDates: date[] }   // 앞 날짜부터. 실행 중이거나 실행 이력이 없는 날짜는 넣지 않는다

AttendanceResult { schedule: ScheduleItem; applicationStatus: 'ACCEPTED'|'COMPLETED'|'NO_SHOW'; settlementId?: long }
```

## 인증 · 회원
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| GET | /api/auth/csrf | 공개 | | 200 `{ token, headerName }` | | MEM-02 |
| POST | /api/auth/signup | 공개 | `email`, `password`, `name`, `phone`, `regionCode?: REGION 코드`, `agreeTerms: boolean`, `agreePrivacy: boolean` (검증은 REQUIREMENTS 6절) | 201 `MemberMe`. 세션을 만들지 않는다(로그인은 따로 한다). 두 동의 시각에 가입 시각을 남긴다 | SIGNUP_LIMIT(429, 그 IP의 오늘 가입이 REQUIREMENTS 6절 "IP별 하루 가입 수"에 이름. 입력 검증 다음, 이메일 중복 앞에 본다), DUPLICATE(이메일, field email), INVALID_INPUT(field agreeTerms·agreePrivacy: true가 아님. MVC), TOO_MANY_REQUESTS(429), SERVICE_UNAVAILABLE(503) | MEM-01, MEM-10 |
| POST | /api/auth/login | 공개 | `email`, `password`, `otp?`(숫자 6자리. 인증 앱을 등록한 관리자만 본다) | 200 `MemberMe`. 세션에 `passwordChangeRequired`, `otpSetupRequired`를 담는다 | UNAUTHORIZED(불일치), ACCOUNT_SUSPENDED(403), TEMPORARY_PASSWORD_EXPIRED(403. 임시 비밀번호의 유효 시간이 지남), OTP_REQUIRED(401. 관리자가 인증번호를 보내지 않음), OTP_INVALID(401. 인증번호가 틀림), INVALID_INPUT(field otp. 숫자 6자리가 아님. field email 100자, field password 64자를 넘음), LOGIN_LOCKED(423, P2. 그 이메일과 IP가 잠김), CONFLICT_RETRY(409. 확인하는 사이 비밀번호가 바뀜), TOO_MANY_REQUESTS(429), SERVICE_UNAVAILABLE(503) | MEM-02, 09, 13 |
| POST | /api/auth/password-reset-request | 공개 | `email` (REQUIREMENTS 6절 email의 정규화와 형식·길이. 가입의 ASCII 검사는 하지 않는다) | 204. 이메일이 있는지와 상관없이 같다 | INVALID_INPUT(field email: 형식·길이. MVC), TOO_MANY_REQUESTS(429) | MEM-12 |
| POST | /api/auth/logout | 공개(세션이 없어도 204) | | 204 | | MEM-02 |
| GET | /api/members/me | 회원, 관리자 | | 200 `MemberMe` | | MEM-03 |
| PATCH | /api/members/me | 회원, 관리자 | `name?`, `phone?`, `regionCode?` (검증은 REQUIREMENTS 6절) | 200 `MemberMe` | INVALID_STATE(잠근 뒤 본인이 ACTIVE가 아님. 정지·탈퇴 처리와 경쟁한 요청) | MEM-03 |
| PATCH | /api/members/me/password | 회원, 관리자 | `currentPassword`, `newPassword` (검증은 REQUIREMENTS 6절) | 204. `member.credential_version`을 1 올리고 `password_change_required`를 FALSE, `temporary_password_expires_at`을 NULL로 한다. 커밋 뒤 이 요청의 세션에 새 값과 변경 필요 없음을 담고, 같은 회원의 다른 세션을 `SessionRegistry`로 만료한다. 만료가 실패해도 다른 세션은 값이 달라 다음 요청이 401 UNAUTHORIZED다. 이 요청의 세션은 그대로 둔다 | 현재 비밀번호 불일치는 400 INVALID_INPUT(field currentPassword), 새 비밀번호가 현재 비밀번호와 같음 400 INVALID_INPUT(field newPassword), PASSWORD_LOCKED(423. 같은 회원과 IP가 연속으로 틀림), INVALID_STATE(본인이 ACTIVE가 아님. 정지·탈퇴 처리와 경쟁한 요청), CONFLICT_RETRY(확인하는 사이 비밀번호가 바뀜), TOO_MANY_REQUESTS(429), SERVICE_UNAVAILABLE(503) | MEM-03 |
| DELETE | /api/members/me | 회원 | `password` | 204. 커밋 뒤 이 요청의 세션을 무효화하고 `JSESSIONID`·`XSRF-TOKEN` 쿠키를 지운다(로그아웃과 같다). 다른 세션은 `SessionRegistry`로 만료한다 | WITHDRAW_BLOCKED(MEM-05), 비밀번호 불일치 400 INVALID_INPUT(field password), PASSWORD_LOCKED(423. 같은 회원과 IP가 비밀번호 변경·탈퇴에서 연속으로 틀림), INVALID_STATE(본인이 ACTIVE가 아님. 정지·탈퇴 처리와 경쟁한 요청), CONFLICT_RETRY(확인하는 사이 비밀번호가 바뀜), TOO_MANY_REQUESTS(429), SERVICE_UNAVAILABLE(503) | MEM-04, 05 |
| GET | /api/members/me/grade-history | 회원 | `page, size` | 200 `PageResponse<GradeHistoryItem>` | | GRD-04 |
| GET | /api/members/me/grade-progress | 회원 | | 200 `GradeProgress` (기준일은 오늘. 잠금 없는 읽기) | | GRD-09 |
| GET | /api/members/{id}/profile | 회원 | | 200 `MemberProfile` | NOT_FOUND(없는 회원, ADMIN 회원) | GRD-07 |
| GET | /api/members/{id}/reviews | 회원 | `page, size` | 200 `PageResponse<ReviewItem>` (받은 평가, 최신순) | NOT_FOUND(없는 회원, ADMIN 회원) | REV-01 |

- 로그인 판정 순서: 위에서부터 처음 맞는 줄로 응답한다. 401은 모두 같은 메시지다. 정규화한 이메일이 100자(`member.email` 길이)를 넘거나 비밀번호가 64자를 넘으면 가입할 수 없는 값이라 1)부터 보지 않고 실패로 세지 않은 채 400 INVALID_INPUT(field email, password)이다. 큰 문자열이 실패 계수에 남지 않게 한다. 실패 횟수는 정규화한 이메일과 클라이언트 IP의 짝마다 따로 센다. IP는 가입 한도와 같은 `X-Forwarded-For` 값이다. 가입하지 않은 이메일도 같은 방식으로 센다.
  1) 그 이메일과 IP가 잠금 중 → 423 LOGIN_LOCKED. 회원을 읽지 않고 비밀번호를 계산하지 않는다. 실패 횟수와 잠금 시각은 바꾸지 않는다.
  2) 이메일 없음 또는 회원 상태가 WITHDRAWN → 실패 횟수 +1 → 401 UNAUTHORIZED. DB가 찾은 회원의 이메일이 요청 이메일과 글자 그대로 같지 않아도 이메일 없음으로 본다. DB 정렬 규칙이 건너뛰는 문자(제어 문자 등)를 끼워 다른 키로 세는 것을 막는다.
  3) 비밀번호 불일치 → 실패 횟수 +1 → 401 UNAUTHORIZED.
  4) 정지 → 403 ACCOUNT_SUSPENDED. 그 짝의 실패 횟수를 지운다.
  5) `temporary_password_expires_at`이 지금보다 앞이거나 같음 → 403 TEMPORARY_PASSWORD_EXPIRED. 세션을 만들지 않는다. 그 짝의 실패 횟수를 지운다.
  6) ADMIN이고 `otp_secret`이 있음 → 인증번호를 확인한다.
     - `otp`가 없음 → 401 OTP_REQUIRED. 세션을 만들지 않는다. 실패 횟수를 올리지도 지우지도 않는다.
     - 그 회원 id의 인증번호 실패가 잠금 중 → 423 LOGIN_LOCKED. 인증번호를 계산하지 않는다.
     - 지금의 30초 간격 번호와 앞뒤 한 간격 중 맞는 것이 없거나, 맞은 간격이 `otp_last_step` 이하 → 그 짝의 로그인 실패와 그 회원 id의 인증번호 실패를 1씩 올린다 → 401 OTP_INVALID.
     - 맞음 → `otp_last_step`을 맞은 간격으로 쓰고 그 회원 id의 인증번호 실패를 지운다.
  7) 성공 → 그 짝의 실패 횟수를 지운다. 세션의 `otpSetupRequired`는 `MemberMe.otpSetupRequired`와 같다.
- 실패 횟수가 설정값 횟수([ARCHITECTURE](ARCHITECTURE.md) "설정값")에 이르면 그 짝을 지금 + 잠금 시간까지 잠근다. 잠금이 풀리면 0부터 다시 센다. 마지막 실패 뒤 잠금 시간 동안 실패가 없어도 0으로 돌아간다.
- 다른 IP의 실패는 이 IP의 로그인을 막지 않는다. 가입하지 않은 이메일도 같은 횟수에서 잠기므로 423으로 가입 여부를 알 수 없다. 잠금 중에는 비밀번호를 계산하지 않아 맞는 비밀번호인지 알려 주지 않는다.
- 비밀번호는 트랜잭션 밖에서 확인한다. 2)가 아니면 트랜잭션을 열어 `member`를 FOR UPDATE로 다시 읽는다([ARCHITECTURE](ARCHITECTURE.md) "인증"). 다시 읽은 상태가 WITHDRAWN이면 401 UNAUTHORIZED다. 다시 읽은 비밀번호가 처음 읽은 것과 다르면 409 CONFLICT_RETRY이고 실패로 세지 않는다. 그 밖에는 첫 판정의 비밀번호 일치 여부와 다시 읽은 행으로 3)~7)을 가린다. 6)의 `otp_last_step` 쓰기도 이 트랜잭션에서 한다.
- 판정이 끝나면 실패 횟수를 기록한다. 그때 같은 이메일과 IP가 다른 요청으로 이미 잠겼으면 기록하지 않고 423 LOGIN_LOCKED다. 비밀번호가 맞았어도 같다.
- 인증번호 실패는 IP와 상관없이 회원 id 하나로 센다. 횟수와 잠금 시간은 로그인과 같은 설정값이다. 비밀번호를 아는 사람만 이 횟수를 올릴 수 있다.
- 탈퇴 판정 순서: 본인 `member` 일반 SELECT → ACTIVE 아님 409 INVALID_STATE → 본인 회원 id와 IP의 짝이 잠금 중 423 PASSWORD_LOCKED → 비밀번호 불일치인데 다시 읽은 비밀번호가 처음 읽은 것과 다름 409 CONFLICT_RETRY(실패로 세지 않는다) → 비밀번호 불일치 400 INVALID_INPUT(field password) → 본인 `member` FOR UPDATE → ACTIVE 아님 409 INVALID_STATE → 비밀번호가 처음 읽은 것과 다름 409 CONFLICT_RETRY → MEM-05 위반 409 WITHDRAW_BLOCKED.
- 비밀번호 변경 판정 순서: 본인 `member` 일반 SELECT → ACTIVE 아님 409 INVALID_STATE → 본인 회원 id와 IP의 짝이 잠금 중 423 PASSWORD_LOCKED → 현재 비밀번호 불일치인데 다시 읽은 비밀번호가 처음 읽은 것과 다름 409 CONFLICT_RETRY(실패로 세지 않는다) → 현재 비밀번호 불일치 400 INVALID_INPUT(field currentPassword) → 새 비밀번호가 현재 비밀번호와 같음 400 INVALID_INPUT(field newPassword) → 본인 `member` FOR UPDATE → ACTIVE 아님 409 INVALID_STATE → 비밀번호가 처음 읽은 것과 다름 409 CONFLICT_RETRY.
- 비밀번호 변경과 탈퇴의 현재 비밀번호 실패 횟수는 회원 id와 IP의 짝 하나로 함께, 로그인과 같은 설정값으로 센다. 현재 비밀번호가 틀리면 +1이고, 맞으면 그 짝의 횟수를 지운다. 비밀번호를 계산하는 사이 다른 요청이 같은 짝을 잠갔으면 기록하지 않고 423 PASSWORD_LOCKED다.
- 비밀번호 변경 강제: 세션의 `passwordChangeRequired`가 참이면 `MemberStatusFilter`가 아래 허용 목록 밖의 요청을 403 PASSWORD_CHANGE_REQUIRED로 막는다. 허용 목록은 `GET /api/auth/csrf`, `GET /actuator/health`, `POST /api/auth/login`, `GET /api/members/me`, `PATCH /api/members/me/password`뿐이다. `POST /api/auth/logout`은 `LogoutFilter`가 이 필터보다 먼저 처리해 언제나 204다. 공개 엔드포인트도 막는다. 공개 조회도 로그인 주체가 있으면 작성자·관리자 권한으로 답하기 때문이다. 세션 값은 로그인이 `member.password_change_required`에서 읽어 담고 비밀번호 변경이 거짓으로 바꾼다. 임시 비밀번호 발급은 `credential_version`을 올려 기존 세션을 401로 끝내므로 세션 값이 DB와 어긋나지 않는다. 만료(`temporary_password_expires_at`)는 로그인에서만 본다.
- 인증 앱 등록 강제: 세션의 `otpSetupRequired`가 참이고 `passwordChangeRequired`가 거짓이면 `MemberStatusFilter`가 아래 허용 목록 밖의 요청을 403 OTP_SETUP_REQUIRED로 막는다. 허용 목록은 `GET /api/auth/csrf`, `GET /actuator/health`, `POST /api/auth/login`, `GET /api/members/me`, `POST /api/admin/otp`, `POST /api/admin/otp/confirm`뿐이다. `POST /api/auth/logout`은 막히지 않는다. 둘 다 참이면 비밀번호 변경 강제가 먼저다. 세션 값은 로그인이 담고 등록 확인이 그 요청의 세션만 거짓으로 바꾼다. 같은 관리자의 다른 미등록 세션은 등록 뒤에도 403이고 다시 로그인해야 한다. 분실 복구는 `credential_version`을 올려 기존 세션을 401로 끝낸다.
- 탈퇴(`DELETE /api/members/me`)의 처리와 그 뒤 지원 취소는 REQUIREMENTS MEM-04, E-15다.
- 프로필·평가 조회 대상이 WITHDRAWN이면 200으로 주고 `name`은 `탈퇴회원`이다. 평가 목록의 `reviewerName`도 쓴 회원이 탈퇴했으면 `탈퇴회원`이다.
- 프로필의 평균 평점, 완료 건수, 최근 90일 노쇼의 계산 기준은 REQUIREMENTS 3절 산정 기준이다(기준일은 오늘).
- 정지·탈퇴 처리된 회원의 세션은 커밋 후 만료되어 이후 요청은 401.

## 공통코드
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| GET | /api/codes/{groupCode} | 공개 | groupCode: `REGION`, `CROP`, `WORK_TYPE`, `REPORT_REASON` | 200 `CodeItem[]` (use_yn=Y, sort_order 순. 그룹의 use_yn이 N이면 빈 배열). `Cache-Control: private, max-age=600`이라 브라우저가 10분 동안 다시 묻지 않는다 | NOT_FOUND(없는 그룹) | ADM-01 |

## 공고
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| GET | /api/jobs | 공개 | `keyword?: string(공백을 지우고 1~50자, 부분 일치), searchType?: all\|title\|content\|poster(기본 all, keyword가 없으면 쓰지 않음), regionCode?: string[], cropCode?: string[], workTypeCode?: string[], dateFrom?: date, dateTo?: date, minWage?: int, wageType?: DAILY\|HOURLY, lat?: decimal, lng?: decimal, radiusKm?: int, sort?: latest\|wageDesc\|workDateAsc\|distanceAsc(기본 latest), cursor?, size`. 기간 조건은 REQUIREMENTS 6절 날짜 규칙, 검색어 조건은 REQUIREMENTS 6절 keyword·searchType, 기준 위치 조건은 REQUIREMENTS 6절 "공고 검색 기준 위치"와 E-30. `lat`·`lng`가 있으면 반경 안의 OPEN 공고만 돌려주고 `JobSummary.distanceKm`를 채운다. 비로그인은 기준 위치와 `searchType=poster`를 쓸 수 없고 `all`은 작성자 이름을 보지 않는다. 비로그인이 `keyword`를 쓰면 글에 구인자 이름이나 번지가 있는 공고는 빠진다(E-44) | 200 `CountedCursorPage<JobSummary>` | UNAUTHORIZED(비로그인이 `lat`·`lng`나 `keyword`와 `searchType=poster`를 줌), INVALID_INPUT(field keyword: 공백을 지우고 51자 이상 / field searchType: 허용 목록 밖 / field sort: 허용 목록 밖이거나 `distanceAsc`인데 lat·lng 없음 / field lat·lng·radiusKm: 하나만 있음, 범위 밖, 허용 목록 밖(REQUIREMENTS 6절) / field dateFrom·dateTo: MySQL DATE 범위 밖 / field dateTo: dateFrom > dateTo / field minWage: 음수 / field wageType: 허용 목록 밖 / field cursor: REQUIREMENTS 6절 "커서 목록"(서비스가 정렬과 맞는지 보므로 다른 field 오류와 함께 오지 않는다). cursor를 빼면 모두 MVC, 조건은 REQUIREMENTS 6절). 코드 필터는 검사하지 않는다("공통" 공통코드 값 검사). `radiusKm`의 허용 목록 검사는 lat·lng가 없어도 한다 | JOB-03, JOB-08 |
| GET | /api/jobs/date-counts | 공개 | `from: date, to: date`(REQUIREMENTS 6절)와 `GET /api/jobs`의 검색 조건(`dateFrom`, `dateTo`, `sort`, `cursor`, `size`는 뺀다) | 200 `[{ workDate: date; count: int }]`. 공고가 있는 날짜만 오름차순. 수는 그 날짜 하루로 최신순 검색한 건수와 같다. 검색처럼 기준 위치가 없으면 최신 OPEN 공고 20,000건에서 센다. 검색의 `totalElements`는 1,000에서 멈추지만 이 수는 멈추지 않는다. 비로그인 제한과 검색어 규칙도 검색과 같다 | INVALID_INPUT(field from·to: 없음, MySQL DATE 범위 밖 / field to: from보다 빠르거나 42일을 넘음), 검색과 같은 오류 | JOB-03 |
| GET | /api/jobs/{id} | 공개 | | 200 `JobDetail` | NOT_FOUND(조회할 수 없는 공고, 아래 "조회 가능 여부") | JOB-03, JOB-08 |
| POST | /api/jobs | 회원 | `title`, `regionCode`, `cropCode`, `workTypeCode`, `address`, `latitude`, `longitude`, `startTime`, `endTime`, `restMinutes?`, `headcount`, `dailyWage`나 `hourlyWage` 하나, `description?`, `workDetail?`, `workDates: date[]` (검증은 REQUIREMENTS 6절, 작업일은 E-08, 좌표는 필수이고 범위는 REQUIREMENTS 6절 "공고 위치") | 201 `JobDetail` (OPEN) | INVALID_INPUT, INVALID_STATE(잠근 뒤 본인이 ACTIVE가 아님. 정지·탈퇴 처리와 경쟁한 요청), DAILY_LIMIT(REQUIREMENTS 6절 "회원별 하루 등록 수". 회원 잠금 뒤에 본다). 헤더 `Idempotency-Key?`는 아래 "공고 등록 요청 키" | JOB-01, JOB-08 |
| GET | /api/jobs/mine | 회원 | `status?, page, size` | 200 `PageResponse<JobSummary>` (본인 공고, 모든 상태, 최신순) | | JOB-01 |
| GET | /api/jobs/mine/open-dates | 회원 | | 200 `MyOpenDates`. 작업일이 모두 내일 이후이고 자리가 남은 본인 OPEN 공고 중 가장 먼저 시작하는 공고(같으면 id가 작은 공고)의 자리가 남은 날짜. 가려진 공고는 뺀다. 그런 공고가 없으면 `jobPostId`와 `jobTitle`은 null, `dates`는 빈 배열 | | SEK-02 |
| PATCH | /api/jobs/{id} | 구인자 | POST와 같은 필드, 모두 선택 | 200 `JobDetail` | INVALID_STATE(OPEN이 아님, 진행 중 지원이나 OFFERED 제안이 있는데 제한 항목 수정), INVALID_INPUT(빈 본문, E-04) | JOB-01, JOB-08 |
| DELETE | /api/jobs/{id} | 구인자 | | 204 | INVALID_STATE(E-13 조건 아님. 그 공고를 가리키는 신고가 있어도 이 오류다) | JOB-01 |
| POST | /api/jobs/{id}/cancel | 구인자 | `reason` (REQUIREMENTS 6절 처리 사유) | 200 `JobDetail` (CANCELED) | INVALID_STATE(OPEN·CLOSED 아님, 오늘 > 마지막 작업일, ACCEPTED 지원 중 DISPUTED 근무나 이의 가능 근무가 있는 지원이 있음(REQUIREMENTS E-21)), ATTENDANCE_UNCHECKED(ACCEPTED 지원 중 오늘 코드 없이 출근을 신고한 PENDING 근무가 있는 지원이 있음(REQUIREMENTS E-16). 두 오류에 모두 걸리면 지원 id가 가장 작은 지원의 오류다) | JOB-05 |
| POST | /api/jobs/{id}/files | 구인자 | multipart `file` (형식·크기·장수는 REQUIREMENTS 6절) | 201 `JobFileItem` | 아래 "사진 업로드 판정 순서"의 INVALID_STATE, INVALID_INPUT, FILE_INVALID, PHOTO_QUOTA, TOO_MANY_UPLOADS, SERVICE_UNAVAILABLE. 파일당 크기 초과는 MVC의 413 PAYLOAD_TOO_LARGE로 서비스에 오기 전에 끝난다 | JOB-02 |
| DELETE | /api/jobs/{id}/files/{fileId} | 구인자 | | 204 | INVALID_STATE(수정할 수 없는 상태) | JOB-02 |
| GET | /api/files/{fileId} | 공개 | | 200 이미지 바이너리. `If-None-Match`가 맞으면 304. `Cache-Control: private, no-cache` | NOT_FOUND(없는 파일, 파일의 공고를 조회할 수 없음) | JOB-02 |
| GET | /api/files/{fileId}/thumbnail | 공개 | | 200 이미지 바이너리. 썸네일이 없는 사진은 원본이다. 형식은 원본과 같다. `If-None-Match`가 맞으면 304. `Cache-Control: private, max-age=300`이라 브라우저가 5분 동안 다시 묻지 않는다 | NOT_FOUND(위 행과 같다) | JOB-02 |

규칙
- 조회 가능 여부: HIDDEN 공고와 작성자가 ACTIVE가 아닌 공고는 작성자와 관리자만 조회할 수 있다. 나머지에게는 404다 (E-05, JOB-03). 임시로 가려진 공고(`blinded_at`이 있음, REQUIREMENTS E-33)는 작성자, 관리자, 그 공고에 진행 중 지원(APPLIED·ACCEPTED)이나 OFFERED 제안이 있는 회원만 조회할 수 있고 나머지에게는 404다. 두 조건에 함께 걸리면 앞 조건(작성자와 관리자만)을 따른다. 지원(`POST /api/jobs/{id}/applications`)과 문의 등록, 사진 조회(`GET /api/files/{fileId}`, `GET /api/files/{fileId}/thumbnail`)는 이 조회 가능 여부를 그대로 따른다. 가려진 공고로 보내는 일 제안은 "일 제안"의 제안 보내기 판정 7에서 409 INVALID_STATE다 (RPT-08).
- 검색(`GET /api/jobs`)은 OPEN 공고만 대상이다. 임시로 가려진 공고는 뺀다(REQUIREMENTS E-33). 첫 작업일이 오늘이거나 지난 공고도 뺀다. 그런 공고는 지원할 수 없다(E-02). 날짜별 수도 같다. 작성자가 ACTIVE가 아닌 공고는 빼고, 로그인한 경우 차단 관계 회원의 공고도 뺀다 (E-05, RPT-06).
- 작업일 검증(E-08) 위반은 400 INVALID_INPUT, `fieldErrors[].field = "workDates"`.
- 위치(E-30): 등록의 `latitude`·`longitude`는 필수이고 범위 검사는 MVC다(REQUIREMENTS 6절). 수정에서 `null`은 MVC 400이다(NULL을 허용하지 않는 필드). 좌표는 요청에 넣기만 해도(값이 같아도) 진행 중 지원이 있으면 제한 항목이다. 응답의 `JobDetail.latitude`·`longitude`와 `address`는 공고를 조회할 수 있는 회원과 관리자에게 같다. 비로그인에게는 좌표가 null이고 `address`는 시군구까지만이다(E-44).
- 반경 검색(`GET /api/jobs`, E-30): `lat`·`lng`는 함께 주고, `radiusKm`가 없으면 기본 반경이다(REQUIREMENTS 6절). 거리는 `ST_Distance_Sphere`의 구면 거리다. 좌표가 없는 공고는 결과에서 빠진다. `totalElements`는 반경 조건을 적용한 건수다. `sort=distanceAsc`의 동순위는 `id` 내림차순이다. 400의 `fieldErrors[].message`(확정): `lat`·`lng` 한쪽만 있으면 "필수 항목입니다. 값을 입력하거나 고르세요.", 범위 밖이면 위치 입력과 같은 "위도는 33.0~38.7 사이로 입력하세요."·"경도는 124.5~132.0 사이로 입력하세요.", 목록 밖 `radiusKm`는 "반경은 1, 3, 5, 10, 20, 50km 중에서 고르세요.", 기준 위치 없는 `distanceAsc`는 "가까운순은 기준 위치가 있을 때만 쓸 수 있습니다.", 숫자가 아닌 값은 형식 오류 문구다. 한 요청에서 이 순서로 처음 걸린 하나만 돌려준다(lat·lng 짝, lat 범위, lng 범위, radiusKm, sort). `GET /api/jobs/mine`, `GET /api/admin/jobs`는 기준 위치를 받지 않는다.
- 파일 검증 위반은 FILE_INVALID, 파일당 크기 초과는 PAYLOAD_TOO_LARGE다 (REQUIREMENTS 6절).
- 수정(PATCH, 사진 추가·삭제): 가능 상태와 수정 후 상태는 REQUIREMENTS 4.1절과 E-04다. 진행 중 지원이 있는 OPEN 공고에서 `description`과 사진 외 필드(`title`, `regionCode`, `cropCode`, `workTypeCode`, `address`, `latitude`, `longitude`, `startTime`, `endTime`, `restMinutes`, `headcount`, `dailyWage`, `hourlyWage`, `workDetail`, `workDates`)를 요청에 넣으면 값이 같아도 409 INVALID_STATE다.
- 수정·사진 추가·삭제는 공고의 상태를 바꾸지 않는다. OPEN 공고만 수정할 수 있고 OPEN을 유지한다. 구인자 `member`는 잠그지 않는다.
- 공고 수정 판정 순서(`PATCH /api/jobs/{id}`). 앞에서 걸린 오류 하나만 돌려준다. MVC 요청 검증(REQUIREMENTS 6절 형식·길이, NULL을 허용하지 않는 필드의 `null`)은 이 순서보다 앞이다. 빈 본문은 MVC에서 거르지 않고 2단계에서 판정한다. `workDates`의 E-08 검사(날짜 범위, 개수, 중복)는 MVC에서 하지 않고 5단계에서 한다.
  1. `job_post` FOR UPDATE와 당사자 권한 판정("지원 · 근무" 규칙). 404 NOT_FOUND 또는 403 FORBIDDEN.
  2. 빈 본문이면 400 INVALID_INPUT(E-04).
  3. 수정할 수 없는 상태(E-04)면 409 INVALID_STATE.
  4. 진행 중 지원이 있는데 제한 항목(위 "수정" 항목)을 요청에 넣었으면 409 INVALID_STATE. 그다음 완료(COMPLETED)나 노쇼(NO_SHOW) 지원이 있거나 취소된 지원의 근무가 남은 공고인데 요청에 `workDates`가 있으면 409 INVALID_STATE(E-04). 그다음 요청의 `headcount`가 어느 작업일의 수락 인원보다 작으면 409 INVALID_STATE(E-04).
  5. 요청의 `workDates`가 E-08(날짜 범위, 개수, 중복)을 어기면 400 INVALID_INPUT(field workDates). 다음으로 요청에 `latitude`·`longitude` 중 하나만 있으면 400 INVALID_INPUT(field는 없는 쪽, E-30). 그다음 요청 값과 기존 값을 합친 끝나는 시간, 쉬는 시간, 시급 공고의 하루 급여가 REQUIREMENTS 6절을 어기면 400 INVALID_INPUT(field는 endTime, restMinutes, hourlyWage 순으로 처음 걸린 하나). 그다음 요청의 공통코드 필드가 없거나 비활성이면 400 INVALID_INPUT(field는 그 필드, "공통" 공통코드 값 검사).
- 삭제는 E-13, 취소는 JOB-05와 E-16을 따른다.
- 사진 삭제 판정 순서: `job_post` FOR UPDATE와 "지원 · 근무"의 당사자 권한 판정을 먼저 한다. 그다음 `fileId`가 없거나 그 공고의 파일이 아니면 404 NOT_FOUND다. 그 뒤 표의 INVALID_STATE, INVALID_INPUT 순서다.
- 사진 업로드 판정 순서. 앞에서 걸린 오류 하나만 돌려준다.
  1. `job_post` FOR UPDATE와 당사자 권한 판정("지원 · 근무" 규칙). 404 NOT_FOUND 또는 403 FORBIDDEN.
  2. 수정할 수 없는 상태(E-04)면 409 INVALID_STATE.
  3. 파일 검사(형식·시그니처·빈 파일·원본 파일 이름 길이·장수, REQUIREMENTS 6절)에 걸리면 400 FILE_INVALID.
     장수 다음에 그 회원의 사진 합계와 이 사진의 크기가 REQUIREMENTS 6절 "회원별 사진 총용량"을 넘으면 409 PHOTO_QUOTA다. 잠금 없는 판정은 요청의 파일 크기로, 잠근 뒤에는 메타데이터를 지운 크기로 본다.
     1~3은 잠금 없이 먼저 판정하고, 썸네일을 만들어 디스크에 저장한 뒤 `job_post`를 잠그고 권한, 상태, 장수, 용량을 같은 순서로 다시 판정한다.
     잠금 없는 판정에서 권한, 상태, 장수, 용량을 본 뒤 그 회원의 업로드를 이미 2건 처리하고 있으면 429 TOO_MANY_UPLOADS다. 아니고 업로드 디렉터리의 남은 공간이 1GB보다 적거나 전체가 이미 20건이면 503 SERVICE_UNAVAILABLE이다. 모두 사진을 검사하지 않는다(본문은 이미 받은 뒤다).
  4. 통과하면 행을 INSERT한다. 디스크에는 메타데이터를 지운 사진을 저장한다. `sizeBytes`는 저장한 크기다. 롤백 시 새 파일 처리는 [ARCHITECTURE](ARCHITECTURE.md) "코드 구조"다.
- 저장하는 `content_type`은 요청 헤더 값이 아니라 파일 시그니처로 판정한 값이다(ERD `job_post_file`).

## 공고 문의
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| GET | /api/jobs/{id}/questions | 공개 | `page, size` | 200 `PageResponse<JobQuestionItem>` (최신순) | NOT_FOUND(조회할 수 없는 공고, "공고" 조회 가능 여부) | JOB-06 |
| POST | /api/jobs/{id}/questions | 회원 | `content` (검증은 REQUIREMENTS 6절) | 201 `JobQuestionItem` | 아래 "문의 등록 판정 순서"의 NOT_FOUND, INVALID_STATE, BLOCKED, DAILY_LIMIT | JOB-06 |
| DELETE | /api/jobs/{id}/questions/{questionId} | 질문자 | | 204 | 아래 "문의 삭제 판정 순서"의 NOT_FOUND, FORBIDDEN, INVALID_STATE | JOB-06 |
| PUT | /api/jobs/{id}/questions/{questionId}/answer | 구인자 | `answer` (검증은 REQUIREMENTS 6절) | 200 `JobQuestionItem` | 아래 "문의 답변 판정 순서"의 NOT_FOUND, FORBIDDEN | JOB-07 |

규칙은 REQUIREMENTS E-18이다.
- 문의 목록은 공고 상세와 같은 조회 가능 여부를 쓴다. 차단 관계는 보지 않는다.
- 문의 등록 판정 순서. 앞에서 걸린 오류 하나만 돌려준다. MVC 요청 검증은 이 순서보다 앞이다. 잠금은 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 문의 등록 행이다.
  1. `job_post` FOR SHARE. 공고가 없거나 호출자가 조회할 수 없으면 404 NOT_FOUND.
  2. 질문자·구인자 `member` FOR SHARE(id 오름차순). 잠근 뒤 질문자 본인이 ACTIVE가 아니면 409 INVALID_STATE (정지·탈퇴 처리와 경쟁한 요청). 구인자의 상태는 보지 않는다. 1을 지난 뒤 구인자가 정지되면 문의는 보이지 않는 공고에 남고, 정지가 풀리면 다시 보인다.
  3. 본인 공고면 409 INVALID_STATE.
  4. 공고가 OPEN이 아니면 409 INVALID_STATE.
  5. 구인자와 활성 차단이 있으면 409 BLOCKED.
  6. 질문자가 그 공고에 남긴 문의가 REQUIREMENTS 6절 한도 이상이면 409 INVALID_STATE. 건수는 일반 SELECT로 센다. 같은 회원의 동시 요청이 한도를 넘길 수 있고 막지 않는다.
  7. 질문자가 오늘 남긴 문의가 REQUIREMENTS 6절 "회원별 하루 등록 수" 이상이면 429 DAILY_LIMIT. 6과 같이 일반 SELECT로 세고 동시 요청은 막지 않는다.
- 문의 삭제 판정 순서. 공고를 거치지 않고 `job_question.asker_id`로 판정한다("지원 · 근무" 당사자 권한 판정의 대상이 아니다).
  1. `questionId`가 없거나 경로의 공고에 달린 문의가 아니면 404 NOT_FOUND.
  2. 질문자가 본인이 아니면 403 FORBIDDEN.
  3. 답변이 있으면 409 INVALID_STATE. 삭제는 답변이 없다는 조건을 건 DELETE로 하고, 지운 행이 0이면(경쟁한 답변) 409 INVALID_STATE다.
- 문의 답변 판정 순서. MVC 요청 검증은 이 순서보다 앞이다.
  1. "지원 · 근무" 규칙의 당사자 권한 판정(구인자가 당사자, 잠그지 않는 API). 404 NOT_FOUND 또는 403 FORBIDDEN.
  2. `questionId`가 없거나 그 공고에 달린 문의가 아니면 404 NOT_FOUND.
  3. 첫 답변인지는 UPDATE 결과로 정한다. 먼저 `answer IS NULL` 조건을 건 UPDATE로 답변과 답변 시각을 쓴다. 바꾼 행이 1이면 첫 답변이고 QUESTION_ANSWERED 알림을 만든다. 0이면 조건 없는 UPDATE로 답변과 답변 시각을 덮어쓰고 알림을 만들지 않는다. 이 UPDATE도 바꾼 행이 0이면(경쟁한 삭제) 404 NOT_FOUND.
- 답변은 공고 상태와 무관하게 한다. 이미 답변이 있으면 덮어쓴다.

## 지원 · 근무
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| POST | /api/jobs/{id}/applications | 회원 | `workDates: date[]` (지원할 날짜. 검증은 REQUIREMENTS 6절 지원·제안 workDates, E-27) | 201 `ApplicationItem` (APPLIED, workDates 포함) | INVALID_INPUT(field workDates: 없음·빈 배열·날짜 형식 위반은 MVC), 아래 "지원 검사 순서"의 INVALID_INPUT(field workDates), NOT_FOUND, INVALID_STATE, BLOCKED, DUPLICATE, DAILY_LIMIT | APP-01, RPT-06, APP-07 |
| GET | /api/jobs/{id}/applications | 구인자 | `status?, sort?: 'appliedAt'\|'reliability'(기본 appliedAt, REQUIREMENTS 6절 지원자 목록 sort), workDate?: date(그 날짜를 고른 지원만), page, size` | 200 `PageResponse<ApplicationItem>` (applicant 포함. `appliedAt`은 지원 시각 오름차순 → `id` 오름차순, `reliability`는 REQUIREMENTS E-32의 순서) | MVC의 INVALID_INPUT(field sort·workDate), 아래 "당사자 권한 판정"의 NOT_FOUND, FORBIDDEN | GRD-07, APP-08, APP-07 |
| GET | /api/applications/mine | 회원 | `status?, page, size` | 200 `PageResponse<ApplicationItem>` (poster 포함, 지원 시각 내림차순) | | APP-01, APP-07 |
| GET | /api/applications/mine/today | 회원 | | 200 `TodayWork` (오늘이 근무일인 내 ACCEPTED 지원. 한 작업자의 근무는 하루에 하나라 많아야 한 건이다. 없으면 `application`이 null) | | APP-04 |
| GET | /api/applications/{id} | 지원자, 구인자 | | 200 `ApplicationItem` (공고 요약 `job` 포함. 작업자 본인에게는 `poster`를 채우고 `applicant`는 null, 구인자에게는 `applicant`를 채우고 `poster`는 null) | 아래 "당사자 권한 판정"의 NOT_FOUND, FORBIDDEN | APP-01, APP-07 |
| POST | /api/applications/{id}/cancel | 지원자, 구인자 | `reason?` (REQUIREMENTS 6절 처리 사유 길이, `cancel_reason`에 저장) | 200 `ApplicationItem` (CANCELED) | 아래 "당사자 권한 판정"의 NOT_FOUND, FORBIDDEN, INVALID_STATE(APPLIED·ACCEPTED 아님, ACCEPTED인데 오늘 > 마지막 작업일, DISPUTED 근무가 있음, 구인자의 취소인데 이의 가능 근무가 있음(REQUIREMENTS E-21)), ACCEPT_CANCEL_LIMIT(구인자의 ACCEPTED 취소가 REQUIREMENTS 6절 "구인자 수락 취소 한도"에 이름. 오늘 > 마지막 작업일의 INVALID_STATE 다음, 근무 이의의 INVALID_STATE 앞에 본다), ATTENDANCE_UNCHECKED(구인자의 ACCEPTED 취소인데 오늘 코드 없이 출근을 신고한 PENDING 근무가 있음(REQUIREMENTS E-16). 마지막에 본다), ATTENDANCE_AWAITING_POSTER(작업자의 ACCEPTED 취소인데 구인자가 처리하지 않은 지난 근무가 있음. 현장 확인 코드로 신고한 근무는 빼고 본다(REQUIREMENTS E-16). 마지막에 본다) | APP-01, JOB-05 |
| POST | /api/applications/{id}/cancel-remaining | 지원자 | 본문 없음 | 200 `ApplicationItem` (ACCEPTED 그대로, `workDates`는 남은 날짜) | "당사자 권한 판정"의 NOT_FOUND, FORBIDDEN(구인자 포함), INVALID_STATE(잠근 뒤 본인이 ACTIVE가 아님, ACCEPTED 아님, 작업자의 취소가 ATTENDANCE_AWAITING_POSTER로 막히는 상태가 아님, 오늘부터 지울 PENDING 근무가 없음(REQUIREMENTS E-16)) | APP-01 |
| POST | /api/applications/{id}/accept | 구인자 | 본문 없음 | 200 `ApplicationItem` (ACCEPTED) | 아래 "수락 검사 순서"의 NOT_FOUND, FORBIDDEN, INVALID_STATE, HEADCOUNT_FULL, SCHEDULE_CONFLICT | APP-02, 03, RPT-06, APP-07 |
| POST | /api/applications/{id}/reject | 구인자 | `reason?` (REQUIREMENTS 6절 처리 사유 길이, `reject_reason`에 저장) | 200 `ApplicationItem` (REJECTED) | 아래 "당사자 권한 판정"의 NOT_FOUND, FORBIDDEN, INVALID_STATE(지원이 APPLIED 아님) | APP-02, APP-07 |
| GET | /api/applications/{id}/schedules | 지원자, 구인자 | | 200 `ScheduleItem[]` (작업일 오름차순) | 아래 "당사자 권한 판정"의 NOT_FOUND, FORBIDDEN | APP-04 |
| PATCH | /api/schedules/{id}/attendance | 구인자 | `attendance: ATTENDED\|NO_SHOW` | 200 `AttendanceResult` | 아래 "출근 체크 판정 순서"의 NOT_FOUND, FORBIDDEN, INVALID_STATE | APP-04 |
| POST | /api/schedules/{id}/check-in | 작업자 | `code?` (REQUIREMENTS 6절 현장 확인 코드 형식) | 200 `ScheduleItem` (checkinAt, checkinType) | 아래 "출근 신고 판정 순서"의 INVALID_INPUT, NOT_FOUND, FORBIDDEN, INVALID_STATE | APP-04 |
| POST | /api/schedules/{id}/dispute | 작업자 | `reason` (REQUIREMENTS 6절 노쇼 이의 reason) | 200 `ScheduleItem` (DISPUTED, dispute 포함) | 아래 "노쇼 이의 판정 순서"의 INVALID_INPUT(field reason), NOT_FOUND, FORBIDDEN, INVALID_STATE | APP-04 |

규칙
- 지원 검사 순서. 앞에서 걸린 오류 하나만 돌려준다.
  1. 공고 조회 가능 여부. 조회할 수 없으면 404 NOT_FOUND. 조회할 수 있으면 이어서 `workDates`가 그 공고의 작업일에 모두 들어 있고 중복이 없는지 본다. 아니면 400 INVALID_INPUT(field workDates, E-27). `job_post` FOR UPDATE를 잡은 뒤 읽은 작업일로 판정한다.
  2. 지원자 본인이 ACTIVE가 아니면 409 INVALID_STATE (정지·탈퇴 처리와 경쟁한 요청).
  3. 본인 공고면 409 INVALID_STATE.
  4. 공고가 OPEN이 아니면 409 INVALID_STATE.
  5. 오늘 >= 첫 작업일이면 409 INVALID_STATE (REQUIREMENTS 6절 날짜 규칙).
  6. 구인자와 활성 차단이 있으면 409 BLOCKED.
  7. 같은 공고에 진행 중 지원이 있으면 409 DUPLICATE.
  8. 같은 공고에 REJECTED 지원이 있으면 409 INVALID_STATE (E-06).
  9. 오늘 같은 공고에 만든 지원이 REQUIREMENTS 6절 "공고별 하루 지원·제안 횟수" 이상이면 429 DAILY_LIMIT, message "이 공고에는 오늘 더 지원할 수 없습니다. 내일 다시 지원하세요.". 공고 행을 잠근 뒤 세므로 동시 요청도 한도를 넘지 않는다.
- 수락 검사 순서. 잠금 절차는 [ARCHITECTURE](ARCHITECTURE.md) "동시성"이다.
  1. 아래 "당사자 권한 판정". 404 NOT_FOUND 또는 403 FORBIDDEN.
  2. 공고가 OPEN·CLOSED가 아니면 409 INVALID_STATE.
  3. 오늘 >= 첫 작업일이면 409 INVALID_STATE (REQUIREMENTS 6절 날짜 규칙).
  4. 지원이 고른 날짜(`job_application_date`) 중 `job_post_date.accepted_count >= headcount`인 날이 하나라도 있으면 409 HEADCOUNT_FULL. 모든 날짜가 차서 CLOSED인 공고도 여기서 걸린다(E-27).
  5. 고른 날짜에 모두 자리가 있는데 CLOSED면 409 INVALID_STATE(첫 작업일이 지나 배치가 마감한 공고).
  6. 지원자가 ACTIVE가 아니면 409 INVALID_STATE (E-15). 잠금 순서("동시성", `member` → 지원)대로 `member`를 FOR SHARE로 잠근 뒤 본다.
  7. 지원이 APPLIED가 아니면 409 INVALID_STATE. 지원을 FOR UPDATE로 잠근 뒤 본다. 6과 7은 코드와 문구가 같아 응답으로 구분되지 않는다.
  8. 지원이 고른 날짜가 작업자의 다른 수락 근무와 하루라도 겹치면 409 SCHEDULE_CONFLICT.
- 당사자 권한 판정: 공고를 거쳐 당사자를 판정하는 API는 모두 이 규칙 하나를 따른다.
  - 대상 API와 당사자: 구인자 권한 API(지원자 목록, 수락, 거절, 출근 체크, 공고 수정·삭제·취소·사진 추가·삭제, 문의 답변)는 그 공고의 작성자가 당사자다. 지원자·구인자 권한 API(지원 조회, 지원 취소, 근무 목록, 평가 작성)는 지원의 작업자와 그 공고의 구인자가 당사자다.
  - 대상(공고, 지원, 근무)이 없으면 404 NOT_FOUND다.
  - 당사자면 이 판정을 통과한다. 공고를 조회할 수 없다는 이유(HIDDEN, 작성자가 ACTIVE가 아님)로 당사자에게 404를 주지 않는다.
  - 당사자가 아니면 호출자 기준 공고 조회 가능 여부(API "공고" 조회 가능 여부)를 본다. 조회할 수 있는 공고면 403 FORBIDDEN, 조회할 수 없는 공고면 404 NOT_FOUND다.
  - 판정에 쓰는 값: `job_post`를 잠그는 API(수락, 거절, 출근 체크, 출근 신고, 노쇼 이의, 지원 취소, 공고 수정·삭제·취소·사진)는 잠근 뒤 읽은 값으로 판정한다([ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"). 잠그지 않는 API(지원자 목록, 지원 조회, 근무 목록, 평가 작성, 문의 답변)는 일반 SELECT로 읽은 값으로 판정한다.
- 연락처(`poster.phone`, `applicant.phone`)는 `ApplicationItem`을 돌려주는 모든 응답(목록, 단건, 지원·수락·거절·취소 응답)에서 REQUIREMENTS E-17 조건으로 채운다. 조건은 응답을 만드는 조회의 읽기 조인(`member.phone`, `settlement.status`)으로 판정한다 (APP-06).
- 취소한 쪽은 `canceled_by`(작업자 APPLICANT, 구인자 POSTER)에 남긴다. ACCEPTED 취소의 기한과 근무 처리는 E-16, 공고 재오픈은 E-02다. ACCEPTED 지원 취소(작업자·구인자)는 같은 트랜잭션에서 자동 승계(E-28)를 한다. 응답은 취소한 지원 하나이고 승계로 수락된 지원은 담지 않는다. 승계된 지원은 지원자 목록과 내 지원 목록으로 확인한다.
- 출근 체크는 E-10, 처리하지 않은 근무는 E-01, 작업자 출근 신고는 E-20, 노쇼 이의는 E-21을 따른다. 지원이 끝나 COMPLETED가 되면 응답의 `settlementId`에 만든 정산 id를 준다. 이의 가능 근무가 남아 지원이 끝나지 않으면 `applicationStatus`는 ACCEPTED이고 `settlementId`는 null이다. 정산은 같은 트랜잭션에서 `SettlementService#createFor`가 만들고 그 반환값의 id다([ARCHITECTURE](ARCHITECTURE.md) "코드 구조").
- 출근 체크 판정 순서. 앞에서 걸린 오류 하나만 돌려준다. 잠금 절차는 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"이다.
  1. 잠그기 전 일반 SELECT에서 근무가 없으면 404 NOT_FOUND.
  2. 당사자 권한 판정(위). 404 NOT_FOUND 또는 403 FORBIDDEN.
  3. 잠근 뒤 다시 읽은 지원이 ACCEPTED가 아니면 409 INVALID_STATE.
  4. 잠근 뒤 다시 읽은 근무가 없으면(경쟁한 ACCEPTED 취소가 지운 경우) 409 INVALID_STATE. 이때 지원은 이미 CANCELED라 3에서 먼저 걸린다.
  5. 근무가 PENDING이 아니면 409 INVALID_STATE.
  6. 오늘 < 작업일이면 409 INVALID_STATE (E-10).
  7. NO_SHOW 요청이고 지금 < `noShowFrom`(작업일 + 공고 `start_time`)이면 409 INVALID_STATE (E-10). message는 "근무 시작 시각부터 노쇼로 처리할 수 있습니다."다. NO_SHOW 요청이고 오늘 > 마지막 작업일 + 3일이면 409 INVALID_STATE이고 message는 "마지막 작업일 3일 뒤까지만 노쇼로 처리할 수 있습니다."다.
  8. NO_SHOW 요청이고 근무의 `checkin_type`이 CODE면 409 INVALID_STATE (E-10, E-20). message는 "작업자가 현장 확인 코드로 출근을 신고한 근무입니다."다.
  9. 처리 뒤 E-10 종료 조건을 채우면 지원을 끝내고 정산을 만든다. NO_SHOW 처리면 같은 트랜잭션에서 작업자에게 ATTENDANCE_NO_SHOW 알림을 만든다(E-19).
- 출근 신고 판정 순서(`POST /api/schedules/{id}/check-in`). 앞에서 걸린 오류 하나만 돌려준다. 잠금 절차는 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 출근 신고 행이다.
  1. 요청 검증. `code`가 null이 아닌데 REQUIREMENTS 6절 형식이 아니면(빈 문자열 포함) 400 INVALID_INPUT(field code). 없거나 null이면 코드 없는 신고다.
  2. 잠그기 전 일반 SELECT에서 근무가 없으면 404 NOT_FOUND.
  3. 당사자 권한 판정. 이 API의 당사자는 그 근무의 작업자뿐이다. 작업자가 아니면 잠근 뒤 읽은 공고로 조회 가능 여부를 보고 403 FORBIDDEN 또는 404 NOT_FOUND다(구인자도 403). 작업자 여부는 바뀌지 않는 `applicant_id`라 잠그기 전과 같다.
  4. 잠근 뒤 다시 읽은 지원이 ACCEPTED가 아니면 409 INVALID_STATE.
  5. 잠근 뒤 다시 읽은 근무가 없으면 409 INVALID_STATE.
  6. 근무가 PENDING이 아니거나 이미 신고했으면(`checkin_at` 있음) 409 INVALID_STATE.
  7. 오늘 ≠ 작업일이면 409 INVALID_STATE (E-20). message는 "근무 당일에만 출근을 신고할 수 있습니다."다.
  8. `code`가 있고 실패 횟수가 REQUIREMENTS 6절 한도에 이르렀으면 409 INVALID_STATE. message는 "코드 입력 횟수를 넘었습니다. 코드 없이 출근을 신고하세요."다.
  9. `code`가 있고 그 근무의 `checkin_code`와 다르면 실패 횟수를 1 올려 커밋하고 400 INVALID_INPUT(field code, "현장 확인 코드가 맞지 않습니다.")이다. 서비스는 코드 불일치를 결과로 돌려주고, 커밋 뒤 컨트롤러가 400으로 바꾼다([ARCHITECTURE](ARCHITECTURE.md) "동시성"의 트랜잭션 행).
  10. 통과하면 `checkin_at`에 지금, `checkin_type`에 CODE(코드가 맞음) 또는 SELF(코드 없음)를 남긴다. 알림은 만들지 않는다.
- 노쇼 이의 판정 순서(`POST /api/schedules/{id}/dispute`). 앞에서 걸린 오류 하나만 돌려준다. 잠금 절차는 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 노쇼 이의 행이다.
  1. 요청 검증. `reason`이 REQUIREMENTS 6절 처리 사유 규칙을 어기면 400 INVALID_INPUT(field reason).
  2. 잠그기 전 일반 SELECT에서 근무가 없으면 404 NOT_FOUND.
  3. 당사자 권한 판정. 당사자는 그 근무의 작업자뿐이고 판정 방법은 출근 신고 판정 순서 3과 같다.
  4. 잠근 뒤 다시 읽은 지원이 ACCEPTED가 아니면 409 INVALID_STATE.
  5. 잠근 뒤 다시 읽은 근무가 이의 가능 근무(E-21: NO_SHOW, `checked_by=POSTER`, `checkin_at` 있음)가 아니면 409 INVALID_STATE. 이미 이의를 낸 근무(DISPUTED, NO_SHOW(ADMIN), ATTENDED(ADMIN))도 여기서 걸린다.
  6. 오늘 > 노쇼로 처리한 날(`checked_at`의 날짜) + 3일이면 409 INVALID_STATE (E-21). message는 "이의 제기 기한이 지났습니다."다.
  7. 통과하면 근무를 DISPUTED로 바꾸고 `attendance_dispute`를 RECEIVED로 만든다(`no_show_at`은 근무의 `checked_at`). 같은 트랜잭션에서 구인자에게 ATTENDANCE_DISPUTED 알림을 만든다(E-19).

## 정산 · 평가
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| GET | /api/settlements | 회원 | `as: POSTER\|WORKER, status?: UNPAID\|PAID, page, size` | 200 `PageResponse<SettlementItem>` (최신순) | | PAY-01, 02 |
| POST | /api/settlements/{id}/paid | 구인자 | 본문 없음 | 200 `SettlementItem` (PAID) | INVALID_STATE(이미 PAID) | PAY-02 |
| POST | /api/applications/{id}/reviews | 지원자, 구인자 | `rating`, `comment?` (검증은 REQUIREMENTS 6절) | 201 `ReviewItem` | 아래 "평가 판정 순서"의 NOT_FOUND, FORBIDDEN, INVALID_STATE(잠근 뒤 작성자가 ACTIVE가 아님 포함), REVIEW_WINDOW_CLOSED, DUPLICATE | REV-01 |

평가 기한과 대상은 E-07이다. 평가 대상은 상대방으로 자동 정해진다.

- 지급 완료는 공고를 거치지 않고 `settlement.poster_id`로 소유자를 판정한다. 판정 순서: `settlement` FOR UPDATE, 없으면 404 NOT_FOUND → `poster_id`가 본인이 아니면 공고 조회 가능 여부와 무관하게 403 FORBIDDEN → 이미 PAID면 409 INVALID_STATE("지원 · 근무" 당사자 권한 판정의 대상이 아니다). 정산 목록은 본인 정산만 돌려준다.

- 평가 판정 순서. 앞에서 걸린 오류 하나만 돌려준다. 잠금은 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 평가 작성 행이다.
  1. 지원을 잠그지 않고 읽는다(`peekParties`). 지원이 없으면 404 NOT_FOUND.
  2. "지원 · 근무" 규칙의 당사자 권한 판정. 당사자가 아니면 403 FORBIDDEN 또는 404 NOT_FOUND. 당사자이면 구인자·작업자 `member`를 FOR SHARE로 읽고 지원을 잠근다(`getParties`). 잠근 뒤 작성자 본인이 ACTIVE가 아니면 409 INVALID_STATE다(정지·탈퇴 처리와 경쟁한 요청. 평가 대상의 상태는 보지 않는다). 3~6은 잠근 뒤 읽은 값으로 판정한다.
  3. 지원이 COMPLETED·NO_SHOW가 아니면 409 INVALID_STATE.
  4. NO_SHOW 지원에 작업자가 평가하면 403 FORBIDDEN (E-07).
  5. 평가 기한(E-07)이 지났으면 409 REVIEW_WINDOW_CLOSED.
  6. 이미 썼으면 409 DUPLICATE (`review` 유니크 제약).

## 신고
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| POST | /api/reports | 회원 | `targetId`, `reasonType: REPORT_REASON 코드`, `content`, `jobPostId?`, `applicationId?`, `seekerPostId?` (검증은 REQUIREMENTS 6절) | 201 `ReportItem` (RECEIVED) | 아래 "신고 접수 판정 순서"의 INVALID_INPUT, NOT_FOUND, FORBIDDEN, INVALID_STATE, DUPLICATE | RPT-01, 02 |
| GET | /api/reports/mine | 회원 | `page, size` | 200 `PageResponse<ReportItem>` (최신순) | | RPT-03 |

- 신고 접수 판정 순서. 앞에서 걸린 오류 하나만 돌려준다. 잠금은 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 신고 접수 행이다. 잠근 뒤에는 신고자 ACTIVE(INVALID_STATE)를 대상 재확인보다 먼저 본다. `member_type`은 바뀌지 않아 대상 재확인은 잠그기 전과 결과가 같다.
  1. 본문 검증(REQUIREMENTS 6절)과 `reasonType` 공통코드 검사("공통"). 위반이면 400 INVALID_INPUT(field는 위반한 필드, 코드 검사는 `reasonType`). `seekerPostId`를 `jobPostId`나 `applicationId`와 함께 주면 400 INVALID_INPUT(field seekerPostId)이다.
  2. 대상 회원이 없으면 404 NOT_FOUND.
  3. 대상이 본인이거나 ADMIN 회원이면 400 INVALID_INPUT(field targetId).
  4. `jobPostId`나 `applicationId`를 줬는데 그 공고·지원이 없으면 400 INVALID_INPUT(field는 없는 쪽). 지원과 공고가 둘 다 없으면 field applicationId 하나만 돌려준다(`peekParties`를 먼저 부른다). 지원은 있고 공고가 없으면 5보다 앞에서 field jobPostId다. `seekerPostId`를 줬는데 그 구직 글이 없으면 400 INVALID_INPUT(field seekerPostId)이다. 지원이 없을 때 `peekParties`가 던지는 404는 여기서 400(field applicationId)으로 바꾼다.
  5. 둘 다 줬는데 지원의 공고가 `jobPostId`와 다르면 400 INVALID_INPUT(field applicationId). `seekerPostId`를 줬고 그 글의 작성자가 `targetId`가 아니면 400 INVALID_INPUT(field seekerPostId)이다(작성자는 바뀌지 않는 값이다).
  - 2~5는 잠그기 전 일반 SELECT로 판정한다(대상 회원 존재·본인·ADMIN 여부를 먼저 보고, 그 뒤 `peekParties`와 공고·구직 글 존재). 5를 통과한 뒤 잠근다. 그사이 공고가 삭제되어 `lockForShare`(글 신고는 `lockForUpdate`)가 404 NOT_FOUND를 던지면 400 INVALID_INPUT(field jobPostId)으로 바꾼다. 6~8은 잠근 뒤 판정한다. 구직 글은 잠근 뒤 읽은 값으로 6을 판정한다.
  - 잠근 뒤 신고자 본인이 ACTIVE가 아니면 409 INVALID_STATE다(정지·탈퇴 처리와 경쟁한 요청. 평가 작성 2와 같다. 대상의 상태는 보지 않는다(E-12)). 6보다 앞에서 본다.
  6. 글 신고의 조회 가능 여부. `jobPostId`만 주고(`applicationId` 없음) 그 공고의 구인자가 `targetId`이면 신고자가 그 공고를 조회할 수 있어야 한다("공고" 조회 가능 여부. 차단 관계는 보지 않는다). `seekerPostId`를 줬으면 신고자가 그 구직 글을 조회할 수 있어야 한다("구직 글 조회 가능 여부", 활성 차단 포함). 아니면 400 INVALID_INPUT(field jobPostId 또는 seekerPostId).
  7. 준 공고·지원이 두 회원 사이의 거래가 아니면 403 FORBIDDEN. 거래의 정의는 아래다. 6을 적용한 글 신고(구인자가 `targetId`이고 `applicationId` 없음)는 거래 이력을 보지 않는다. 구직 글 신고도 보지 않는다.
  8. 같은 신고자가 같은 대상에 낸 RECEIVED 신고가 있으면 409 DUPLICATE.
  9. 접수(INSERT) 뒤 임시 가림 판정(REQUIREMENTS E-33, RPT-08). 오류를 내지 않는 단계다. 글 신고(6을 적용한 공고 신고와 구직 글 신고)면 방금 넣은 신고를 포함해 그 글을 가리키는 RECEIVED 글 신고 수를 센다. 공고는 `job_post_id`가 그 공고이고 `application_id`가 NULL이며 `target_id`가 그 공고의 구인자인 신고, 구직 글은 `seeker_post_id`가 그 글인 신고다. 세는 신고자의 조건(가입 7일 또는 완료한 근무)과 `blind_cleared_at`이 있는 글에서 세는 신고는 REQUIREMENTS 6절 "글 신고 임시 가림 기준"이다. 잠근 글 행의 `blind_cleared_at`을 쓰고, 신고자 `member`와 완료 지원·공고는 일반 SELECT로 읽는다. 수가 기준(REQUIREMENTS 6절 "글 신고 임시 가림 기준") 이상이면 같은 트랜잭션에서 `JobService#blind`·`SeekerPostService#blind`를 부른다. 이미 가려졌거나 대상 상태(공고 OPEN·CLOSED, 구직 글 OPEN)가 아니면 아무것도 바꾸지 않는다. 응답은 가림 여부와 무관하게 201 `ReportItem`이다. 동시 접수가 서로의 신고를 못 보고 기준을 놓치지 않게 글 신고는 그 글을 FOR UPDATE로 잠근다([ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금" 신고 접수 행). 공고 신고가 글 신고인지는 잠그기 전 일반 SELECT로 읽은 바뀌지 않는 `poster_id`가 `targetId`인지로 정하고(`applicationId` 없음), 조회 가능 여부(6)는 지금처럼 잠근 뒤 판정한다.
- "두 회원 사이의 거래": `applicationId`는 두 회원 중 한 명이 작업자이고 다른 한 명이 그 공고의 구인자인 지원이다. `jobPostId`는 두 회원 중 한 명이 구인자이고 다른 한 명이 그 공고에 지원한 이력(상태 무관)이 있는 공고다. 공고·지원을 하나도 주지 않으면 7을 건너뛴다. 구인자가 자기 공고에 지원한 사람을 신고하면(`jobPostId`, 구인자는 신고자) 이 거래 판정이 그대로 적용된다.
- `GET /api/reports/mine`은 `reporter_id`가 본인인 신고만 돌려준다 (RPT-03).
- 글을 신고한 신고는 `GET /api/admin/reports/{id}`의 `postStatus`, `postHiddenReason`, `postLastWorkDate`로 글의 현재 상태를 보인다. 관리자는 관련 글을 기존 내리기 API(`POST /api/admin/jobs/{id}/hide`, `POST /api/admin/seeker-posts/{id}/hide`)로 내린다. 내려도 신고 상태는 바뀌지 않는다. 글이 임시로 가려졌으면 `postBlindedAt`이 있고, 관리자는 다시 보이기 API(`POST /api/admin/jobs/{id}/unblind`, `POST /api/admin/seeker-posts/{id}/unblind`)로 다시 보이게 한다. 다시 보이게 해도 신고 상태는 바뀌지 않는다 (REQUIREMENTS E-33).
- 신고당한 회원에게는 신고자를 알리지 않는다. 회원이 호출하는 API의 응답 DTO(`ReportItem`, `MemberProfile` 등)에는 신고자 필드가 없다. 신고자는 관리자 DTO `ReportAdminDetail`의 `reporter`에만 있다 (RPT-03).
- 탈퇴한 회원도 신고 대상이 될 수 있다 (E-12).

## 구직 글
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| POST | /api/seeker-posts | 회원 | `title`, `regionCode`, `workTypeCode?`, `desiredWage`, `desiredWageType: DAILY\|HOURLY`, `availableDates: date[]`, `intro?` (검증은 REQUIREMENTS 6절, 날짜는 E-24) | 201 `SeekerPostDetail` (OPEN) | 아래 "구직 글 등록 판정 순서"의 INVALID_INPUT, INVALID_STATE, DAILY_LIMIT, DUPLICATE | SEK-01 |
| GET | /api/seeker-posts | 회원·관리자 | `keyword?: string(공백을 지우고 1~50자, 부분 일치), searchType?: all\|title\|content\|seeker(기본 all, keyword가 없으면 쓰지 않음), regionCode?: string[], workTypeCode?: string[], dateFrom?: date, dateTo?: date, maxWage?: int, wageType?: DAILY\|HOURLY, availableOn?: date[], cursor?, size`. 조건은 REQUIREMENTS 6절 구직 글 검색 행. `availableOn`은 그 날짜 가운데 오늘 이후(오늘 포함) 하루라도 일할 수 있는 글이고 최대 31개다. 같은 날짜는 하나로 세고, 비어 있으면 조건이 없는 것과 같다 | 200 `CursorPage<SeekerPostSummary>` (최신순) | INVALID_INPUT(field keyword: 공백을 지우고 51자 이상 / field searchType: 허용 목록 밖 / field dateFrom·dateTo: MySQL DATE 범위 밖 / field dateTo: dateFrom > dateTo / field maxWage: 음수 / field wageType: 허용 목록 밖 / field availableOn: 31개 초과, MySQL DATE 범위 밖 / field cursor: REQUIREMENTS 6절 "커서 목록". 서비스가 보므로 다른 field 오류와 함께 오지 않는다) | SEK-02 |
| GET | /api/seeker-posts/mine | 회원 | `status?, page, size` | 200 `PageResponse<SeekerPostSummary>` (본인 구직 글, 모든 상태, 최신순) | | SEK-01 |
| GET | /api/seeker-posts/{id} | 회원·관리자 | | 200 `SeekerPostDetail` | NOT_FOUND(없거나 아래 "구직 글 조회 가능 여부"를 통과하지 못함) | SEK-02 |
| PATCH | /api/seeker-posts/{id} | 작성자 | POST와 같은 필드, 모두 선택. `workTypeCode`, `intro`는 `null`이면 지운다 | 200 `SeekerPostDetail` | 아래 "구직 글 수정 판정 순서"의 INVALID_INPUT, NOT_FOUND, FORBIDDEN, INVALID_STATE | SEK-01 |
| POST | /api/seeker-posts/{id}/close | 작성자 | 본문 없음 | 200 `SeekerPostDetail` (CLOSED) | NOT_FOUND, FORBIDDEN(작성자 아님), INVALID_STATE(OPEN 아님) | SEK-01 |

규칙
- 구직 글 조회 가능 여부(상세, 제안 보내기의 대상 확인): 작성자와 관리자는 상태와 무관하게 본다. 그 밖의 회원에게는 OPEN이고 작성자가 ACTIVE이며 조회자와 활성 차단이 없고 임시로 가려지지 않은(`blinded_at`이 NULL, REQUIREMENTS E-33) 글만 보인다. 검색(`GET /api/seeker-posts`)도 가려진 글을 뺀다. 날짜가 모두 지난 OPEN 글도 상세는 보이고 `inProgress`가 false다. 통과하지 못하면 404 NOT_FOUND다 (REQUIREMENTS E-24, E-26).
- 검색(`GET /api/seeker-posts`)은 진행 중 구직 글(REQUIREMENTS 4.9절) 중 작성자가 ACTIVE이고 조회자와 활성 차단이 없는 글만 돌려준다. 조회자가 쓴 글도 조건에 맞으면 나온다. `keyword`는 searchType 범위(제목, `intro`, 작성자 `member.name`)의 부분 일치, `workTypeCode`는 그 코드이거나 `work_type_code`가 NULL인 글, `dateFrom`·`dateTo`는 그 기간 안의 날짜가 `seeker_post_date`에 하루라도 있는 글, `wageType`은 `desired_wage_type`이 같은 글, `maxWage`는 `desired_wage <= maxWage`인 글이다. `maxWage`만 주면 일당 글만 견준다. 코드 필터는 공통코드 값 검사를 하지 않는다("공통"의 목록 조회 코드 필터와 같다). 관리자도 같은 조건으로 본다(차단 조건은 관리자에게 쓰지 않는다).
- 구직 글 등록 판정 순서. 앞에서 걸린 오류 하나만 돌려준다.
  1. 요청 검증(REQUIREMENTS 6절. `availableDates`의 E-08 검사는 4단계). 400 INVALID_INPUT.
  2. 작성자 `member` FOR SHARE. ACTIVE가 아니면 409 INVALID_STATE.
  3. 공통코드 값 검사(`regionCode`, `workTypeCode`). 400 INVALID_INPUT.
  4. `availableDates`가 E-08(날짜 범위, 개수, 중복)을 어기면 400 INVALID_INPUT(field availableDates).
  5. 작성자가 오늘 등록한 구직 글이 REQUIREMENTS 6절 "회원별 하루 등록 수" 이상이면 429 DAILY_LIMIT. 건수는 일반 SELECT로 센다.
  6. 작성자의 OPEN 구직 글을 FOR UPDATE로 읽는다. 진행 중이면 409 DUPLICATE이고 message는 "이미 게시 중인 구직 글이 있어요. 그 글을 고치거나 마감한 뒤 새로 써 주세요."다. 날짜가 모두 지났으면 CLOSED로 바꾼다(`closed_at`은 지금).
  7. INSERT. UNIQUE(open_key) 위반(동시 등록)은 Service가 잡아 6단계와 같은 409 DUPLICATE로 바꾼다.
- 구직 글 수정 판정 순서(`PATCH /api/seeker-posts/{id}`). MVC 요청 검증(REQUIREMENTS 6절 형식·길이, NULL을 허용하지 않는 필드(`title`, `regionCode`, `desiredWage`, `desiredWageType`, `availableDates`)의 `null`, `desiredWage`와 `desiredWageType`이 함께 온 요청의 금액 범위)은 이 순서보다 앞이다.
  1. 구직 글 FOR UPDATE. 없으면 404 NOT_FOUND.
  2. 작성자가 아니면 위 "구직 글 조회 가능 여부"로 보이는 글은 403 FORBIDDEN, 보이지 않는 글은 404 NOT_FOUND.
  3. 빈 본문이면 400 INVALID_INPUT.
  4. OPEN이 아니면 409 INVALID_STATE.
  5. 공통코드 값 검사, 요청에 `availableDates`가 있으면 E-08 검사. 400 INVALID_INPUT. 없으면 기존 날짜를 다시 검사하지 않는다(REQUIREMENTS E-24). 다음으로 `desiredWageType`을 지금과 다른 값으로 바꾸면서 `desiredWage`가 없으면 400 INVALID_INPUT(field desiredWage)이다. `desiredWage`만 오면 글의 방식에 맞는 범위로 검사하고 어기면 400 INVALID_INPUT(field desiredWage)이다.
  6. 요청에 있는 필드만 바꾼다. 날짜를 바꾸면 `seeker_post_date`를 지우고 다시 넣고 `first_available_date`·`last_available_date`를 고친다. 필드 값이 지금과 같아도 `updated_at`을 고친다.
- 마감은 구직 글 FOR UPDATE 뒤 수정 판정 순서 1·2와 같게 404·403을 판정하고 OPEN이 아니면 409 INVALID_STATE다. 받은 OFFERED 제안은 그대로 둔다.

## 일 제안
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| POST | /api/seeker-posts/{id}/offers | 회원 (그 공고의 구인자) | `jobPostId: long`, `workDates: date[]` (제안할 날짜. 검증은 REQUIREMENTS 6절 지원·제안 workDates, E-29), `message?` (REQUIREMENTS 6절) | 201 `JobOfferItem` (OFFERED, worker·workDates 포함) | 아래 "제안 보내기 판정 순서"의 INVALID_INPUT, NOT_FOUND, FORBIDDEN, INVALID_STATE, HEADCOUNT_FULL, BLOCKED, DUPLICATE, DAILY_LIMIT | SEK-03 |
| GET | /api/jobs/{id}/offers | 구인자 | `status?, page, size` | 200 `PageResponse<JobOfferItem>` (그 공고로 보낸 제안, worker 포함, 최신순: `offered_at DESC, id DESC`) | "지원 · 근무"의 "당사자 권한 판정"(잠그지 않음)의 NOT_FOUND, FORBIDDEN | SEK-03 |
| GET | /api/offers/received | 회원 | `status?, page, size` | 200 `PageResponse<JobOfferItem>` (받은 제안, poster 포함, 최신순) | | SEK-03 |
| POST | /api/offers/{id}/cancel | 그 제안의 구인자 | 본문 없음 | 200 `JobOfferItem` (CANCELED, canceledBy POSTER) | 아래 "제안 응답 판정 순서"의 NOT_FOUND, FORBIDDEN, INVALID_STATE | SEK-03 |
| POST | /api/offers/{id}/accept | 구직자 | 본문 없음 | 200 `JobOfferItem` (ACCEPTED, applicationId 포함) | 아래 "제안 수락 판정 순서"의 NOT_FOUND, FORBIDDEN, INVALID_STATE, HEADCOUNT_FULL, DUPLICATE, SCHEDULE_CONFLICT | SEK-04, APP-02, APP-03 |
| POST | /api/offers/{id}/decline | 구직자 | 본문 없음 | 200 `JobOfferItem` (DECLINED) | 아래 "제안 응답 판정 순서"의 NOT_FOUND, FORBIDDEN, INVALID_STATE | SEK-04 |

규칙
- 제안 단건 API(`/api/offers/{id}/**`)의 당사자는 철회는 `poster_id`, 수락·거절은 `worker_id`다. 제안이 없으면 404 NOT_FOUND, 당사자가 아니면 403 FORBIDDEN이다. 공고 조회 가능 여부로 403·404를 가르지 않는다. 당사자는 바뀌지 않는 값이라 잠그기 전 일반 SELECT로 판정한다.
- 공고별 제안 목록과 받은 제안 목록은 당사자 자신의 기록이라 차단·정지나 공고 조회 가능 여부로 거르지 않는다(`GET /api/applications/mine`과 같다).
- 제안 보내기 판정 순서(`POST /api/seeker-posts/{id}/offers`). 앞에서 걸린 오류 하나만 돌려준다. 잠금은 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 제안 보내기 행이다.
  1. 요청 검증. `jobPostId`가 없으면 400 INVALID_INPUT(field jobPostId), `workDates`가 없거나 비었거나 날짜 형식이 아니면 400 INVALID_INPUT(field workDates), `message`가 REQUIREMENTS 6절을 어기면 400 INVALID_INPUT(field message).
  2. 구직 글 일반 SELECT. 없거나 호출자 기준 "구직 글 조회 가능 여부"를 통과하지 못하면 404 NOT_FOUND.
  3. 공고 `lockOwnedForUpdate(jobPostId, 호출자)`("지원 · 근무"의 당사자 권한 판정). 404 NOT_FOUND 또는 403 FORBIDDEN. 통과하면 이어서 `workDates`가 그 공고의 작업일에 모두 들어 있고 중복이 없는지 본다. 아니면 400 INVALID_INPUT(field workDates, E-29). 제안 시각(`created_at`, 날짜 규칙의 오늘)은 잠금 직후 한 번 읽는다(수락과 같다).
  4. 구인자·구직자 `member` FOR SHARE(id 오름차순, 본인 글이면 한 행). 구인자가 ACTIVE가 아니면 409 INVALID_STATE.
  5. 구직 글 FOR SHARE로 다시 읽는다. 본인 구직 글이면 409 INVALID_STATE, message "내 구직 글에는 제안할 수 없어요.".
  6. 구직 글이 진행 중이 아니거나(OPEN 아님, 날짜가 모두 지남) 작성자가 ACTIVE가 아니거나 임시로 가려졌으면(`blinded_at`이 있음, REQUIREMENTS E-33. 가려진 글은 2단계에서 404이므로 여기서는 2단계 뒤에 가려진 글이다) 409 INVALID_STATE, message "지금은 제안을 받지 않는 구직 글이에요.". 작성자가 아닌 호출자에게 CLOSED·HIDDEN 구직 글은 2단계에서 404이므로, 여기서 OPEN 아님은 2단계 뒤에 마감된 글이다.
  7. 공고가 OPEN·CLOSED가 아니거나 임시로 가려졌으면(`blinded_at`이 있음, REQUIREMENTS E-33) 409 INVALID_STATE.
  8. 오늘 >= 첫 작업일이면 409 INVALID_STATE (REQUIREMENTS 6절 날짜 규칙).
  9. 제안할 날짜 중 `job_post_date.accepted_count >= headcount`인 날이 하나라도 있으면 409 HEADCOUNT_FULL. 모든 날짜가 차서 CLOSED인 공고도 여기서 걸린다. 제안할 날짜에 모두 자리가 있는데 CLOSED면 409 INVALID_STATE.
  10. 구인자와 구직자 사이에 활성 차단이 있으면(`member_block` FOR SHARE) 409 BLOCKED, message "차단 관계인 회원에게는 제안할 수 없어요.".
  11. 같은 공고에 그 구직자의 진행 중 지원이 있으면 409 DUPLICATE, message "이 구직자가 이미 이 공고에 지원했어요. 지원자 관리에서 수락해 주세요.". 같은 공고·구직자의 OFFERED 제안이 있으면 409 DUPLICATE, message "이 공고로 보낸 제안이 아직 응답을 기다리고 있어요.".
  12. 같은 공고에 그 구직자의 REJECTED 지원이 있거나 DECLINED 제안이 있으면 409 INVALID_STATE, message "이 공고로는 이 구직자에게 다시 제안할 수 없어요.".
  13. 그 공고의 OFFERED 제안 수가 REQUIREMENTS 6절 한도 이상이면 409 INVALID_STATE, message "응답을 기다리는 제안이 많아 더 보낼 수 없어요. 지난 제안을 정리해 주세요.".
  14. 오늘 같은 공고로 그 구직자에게 보낸 제안이 REQUIREMENTS 6절 "공고별 하루 지원·제안 횟수" 이상이면 429 DAILY_LIMIT, message "이 공고로는 이 구직자에게 오늘 더 제안할 수 없어요. 내일 다시 제안해 주세요.". 공고 행을 잠근 뒤 세므로 동시 요청도 한도를 넘지 않는다.
  15. 통과하면 `job_offer`를 OFFERED로 INSERT하고(`poster_id`·`worker_id`는 잠근 공고와 구직 글의 값, `message`의 빈 문자열·공백만 있는 값은 null) 구직자에게 OFFER_RECEIVED 알림을 만든다. UNIQUE(offered_key, job_post_id)는 11단계가 이미 걸러 위반이 나지 않는다(같은 공고의 제안은 `job_post` 잠금으로 줄을 선다).
- 제안 수락 판정 순서(`POST /api/offers/{id}/accept`). 앞에서 걸린 오류 하나만 돌려준다. 잠금은 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 제안 수락 행이다. 3~9는 "지원 · 근무"의 수락 검사 순서와 같은 판정이다.
  1. 제안 일반 SELECT(바뀌지 않는 `job_post_id`, `poster_id`, `worker_id`). 없으면 404 NOT_FOUND.
  2. 호출자가 `worker_id`가 아니면 403 FORBIDDEN.
  3. 공고 `lockForUpdate`. 없으면 404 NOT_FOUND. 수락 시각(`accepted_at`, 날짜 규칙의 오늘)은 잠금 직후 한 번 읽는다.
  4. 구인자·구직자 `member` FOR SHARE(id 오름차순). 구직자가 ACTIVE가 아니면 409 INVALID_STATE.
  5. 제안을 일반 SELECT로 다시 읽어 OFFERED가 아니면 409 INVALID_STATE. 제안 상태를 바꾸는 경로는 모두 3·4단계와 겹치는 잠금을 먼저 잡으므로 커밋된 값으로 충분하다([ARCHITECTURE](ARCHITECTURE.md) "동시성"). 10단계의 제안 UPDATE는 OFFERED 조건이고 0행이면 409 INVALID_STATE로 롤백한다.
  6. 공고가 OPEN·CLOSED가 아니거나 오늘 >= 첫 작업일이면 409 INVALID_STATE.
  7. 제안한 날짜(`job_offer_date`) 중 `job_post_date.accepted_count >= headcount`인 날이 하나라도 있으면 409 HEADCOUNT_FULL. 제안한 날짜에 모두 자리가 있는데 CLOSED면 409 INVALID_STATE.
  8. 같은 공고에 구직자의 진행 중 지원이 있으면 409 DUPLICATE, message "이미 이 공고에 지원했어요. 지원을 취소한 뒤 제안을 수락해 주세요.". REJECTED 지원이 있으면 409 INVALID_STATE.
  9. 제안한 날짜가 구직자의 다른 수락 근무와 하루라도 겹치면 409 SCHEDULE_CONFLICT.
  10. 통과하면 `ApplicationService#acceptOffered`가 `job_application`을 ACCEPTED로 INSERT(`applied_at`·`decided_at`·`accepted_at`은 3단계의 시각)하고, 제안한 날짜의 근무와 `job_application_date`를 만들고(수락과 같다. 현장 확인 코드 포함), 제안한 날짜로 `increaseAccepted`를 부른다. 이어서 제안을 ACCEPTED로 바꾸고 `application_id`, `responded_at`을 남기고 구인자에게 OFFER_ACCEPTED 알림(applicationId 채움)을 만든다. 9 이후 실패하면 모두 롤백되어 제안은 OFFERED로 남는다.
- 제안 응답 판정 순서(철회 `POST /api/offers/{id}/cancel`, 거절 `POST /api/offers/{id}/decline`).
  1. 제안 일반 SELECT. 없으면 404 NOT_FOUND.
  2. 호출자가 당사자(철회는 `poster_id`, 거절은 `worker_id`)가 아니면 403 FORBIDDEN.
  3. 공고 `lockForUpdate` → 제안 FOR UPDATE. OFFERED가 아니면 409 INVALID_STATE.
  4. 철회는 CANCELED(`canceled_by=POSTER`, `canceled_at`)로 바꾸고 구직자에게 OFFER_CANCELED, 거절은 DECLINED(`responded_at`)로 바꾸고 구인자에게 OFFER_DECLINED 알림을 만든다.
- 구인자와 구직자는 정지·탈퇴 상태를 따로 보지 않는다. 정지·탈퇴·차단이 OFFERED 제안을 SYSTEM 취소하므로(REQUIREMENTS E-26) 잠근 뒤의 제안 상태로 판단한다. 수락만 구직자 ACTIVE를 확인한다(지원 수락의 6단계와 같다).
- OFFERED 제안이 있는 공고: 공고 수정 판정 순서 4의 "진행 중 지원이 있는데"는 "진행 중 지원이나 OFFERED 제안이 있는데"로 읽는다. 이때 message는 "응답을 기다리는 제안이 있어서 설명과 사진만 고칠 수 있어요."다(진행 중 지원이 있으면 지금의 message). 공고 삭제(E-13)도 OFFERED 제안이 있으면 409 INVALID_STATE이고 message는 "응답을 기다리는 제안이 있어서 삭제할 수 없어요. 제안을 철회해 주세요."다. 공고의 `JobDetail.hasActiveApplications`와 `JobSummary.editable`·`deletable`은 OFFERED 제안도 진행 중 지원처럼 센다.

## 다시 부르기
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| GET | /api/favorite-workers | 회원 | `page, size` | 200 `PageResponse<FavoriteWorkerItem>` (내가 담은 작업자, 담은 최신순: `created_at DESC, id DESC`) | | SEK-06 |
| GET | /api/favorite-workers/{workerId}/state | 회원 | | 200 `FavoriteState` | NOT_FOUND(없는 회원, 관리자 회원) | SEK-06 |
| POST | /api/favorite-workers | 회원 | `workerId: long` | 201 `FavoriteWorkerItem` | 아래 "담기 판정 순서"의 INVALID_INPUT, NOT_FOUND, INVALID_STATE, BLOCKED, DUPLICATE | SEK-06 |
| DELETE | /api/favorite-workers/{workerId} | 회원 | | 204 | NOT_FOUND(담지 않은 작업자) | SEK-06 |
| POST | /api/favorite-workers/{workerId}/offers | 회원 (담은 구인자) | `jobPostId: long`, `workDates: date[]`, `message?` ("일 제안"의 `POST /api/seeker-posts/{id}/offers`와 같다) | 201 `JobOfferItem` (OFFERED, `seekerPostId` null, worker·workDates 포함) | 아래 "다시 부르기 제안 판정 순서"의 INVALID_INPUT, NOT_FOUND, FORBIDDEN, INVALID_STATE, HEADCOUNT_FULL, BLOCKED, DUPLICATE, DAILY_LIMIT | SEK-07 |

규칙
- 담은 목록은 호출자 자신의 행만 읽고 쓴다. 다른 구인자의 목록은 볼 수 없다. 관리자도 호출할 수 없다(`ADMIN`은 403 FORBIDDEN, 공통 권한 규칙). 목록은 활성 차단(`member_block`)이 있는 작업자를 거른다(REQUIREMENTS E-43). `totalElements`도 거른 뒤의 수다. 작업자 응답(`GET /api/members/**`, 받은 제안 등)에는 담겼다는 값이 없다.
- 담기 판정 순서(`POST /api/favorite-workers`). 앞에서 걸린 오류 하나만 돌려준다. 잠금은 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 다시 부르기 담기·빼기 행이다. `member`를 id 오름차순으로 잡은 뒤 `member_block`을 FOR SHARE로 읽는다(ERD `favorite_worker`).
  1. 요청 검증. `workerId`가 없으면 400 INVALID_INPUT(field workerId). 숫자가 아니면 공통 규칙의 타입 불일치(fieldErrors 빈 배열)다.
  2. 구인자·작업자 `member` FOR SHARE(id 오름차순, 본인이면 한 행). 구인자가 ACTIVE가 아니면 409 INVALID_STATE(탈퇴 파기가 끝난 뒤 새 행이 남지 않게 한다). 작업자가 없거나 ADMIN이면 404 NOT_FOUND.
  3. 본인이면 409 INVALID_STATE, message "나는 담을 수 없어요.".
  4. 작업자가 ACTIVE가 아니면 409 INVALID_STATE, message "지금은 담을 수 없는 작업자예요.".
  5. 호출자의 공고에서 그 작업자의 COMPLETED 지원이 없으면 409 INVALID_STATE, message "함께 일을 마친 작업자만 담을 수 있어요.".
  6. 활성 차단이 있으면(`member_block` FOR SHARE) 409 BLOCKED, message "차단 관계인 회원은 담을 수 없어요.".
  7. 이미 담았으면 409 DUPLICATE, message "이미 담은 작업자예요.". INSERT에서 UNIQUE `(poster_id, worker_id)` 위반(동시 담기)도 같은 오류다.
  8. INSERT. 응답은 목록 항목과 같은 모양이다. 작업자에게 알림을 만들지 않는다.
- 빼기(`DELETE`)는 `member`를 잠그지 않고 `(poster_id, worker_id)` 행의 id를 일반 SELECT로 찾아 그 id로 지운다. 행이 없거나 지운 행이 0이면 404 NOT_FOUND다. 작업자가 정지·탈퇴했거나 차단된 상태여도 뺄 수 있다.
- 상태 확인(`GET .../state`)은 잠그지 않는다. 호출자가 이미 담았으면 `favorited` true이고, 아니면 `favorited` false이고 `eligible`은 담기 판정 3~6을 읽기만 해서 모두 통과하면 true다.
- 다시 부르기 제안 판정 순서(`POST /api/favorite-workers/{workerId}/offers`). 앞에서 걸린 오류 하나만 돌려준다. 잠금은 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 다시 부르기 제안 보내기 행이다. "제안 보내기 판정 순서"에서 구직 글 단계 2·5·6이 빠지고 단계 4가 아래 4로 바뀐다. 나머지는 같은 판정이고 message의 "구직자"는 "작업자"로 읽는다.
  1. 요청 검증. "제안 보내기 판정 순서" 1과 같다.
  2. `favorite_worker` 일반 SELECT. 호출자가 그 작업자를 담지 않았으면 404 NOT_FOUND.
  3. 공고 `lockOwnedForUpdate(jobPostId, 호출자)`와 `workDates` 검사. "제안 보내기 판정 순서" 3과 같다.
  4. 구인자·작업자 `member` FOR SHARE(id 오름차순). 구인자가 ACTIVE가 아니면 409 INVALID_STATE. 작업자가 ACTIVE가 아니면 409 INVALID_STATE, message "지금은 제안을 받을 수 없는 작업자예요.".
  5. "제안 보내기 판정 순서" 7~15와 같다(공고 상태, 첫 작업일, HEADCOUNT_FULL, BLOCKED, DUPLICATE, REJECTED·DECLINED, OFFERED 한도, 하루 횟수, INSERT와 OFFER_RECEIVED 알림). INSERT의 `seeker_post_id`는 NULL이다.
- 수락·거절·철회는 `/api/offers/{id}/**`가 그대로 받고 `seekerPostId`로 분기하지 않는다. 받은 제안 화면은 `seekerPostId`가 null이면 구직 글 링크를 만들지 않는다.

## 알림
| 메서드 | 경로 | 권한 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|---|
| GET | /api/notifications | 회원 | `page, size` | 200 `PageResponse<NotificationItem>` (본인 알림, 최신순. 만든 날짜 + 90일 <= 어제인 알림은 빼고 센다) | | NOT-01 |
| GET | /api/notifications/unread-count | 회원 | | 200 `UnreadCount` (목록과 같은 알림만 센다) | | NOT-01 |
| POST | /api/notifications/{id}/read | 회원 | 본문 없음 | 200 `NotificationItem` (read true). 이미 읽은 알림도 200이고 읽은 시각은 바꾸지 않는다 | NOT_FOUND(없거나 만든 날짜 + 90일 <= 어제인 알림. 이 판정이 먼저라 다른 회원의 지난 알림도 404), FORBIDDEN(다른 회원의 알림) | NOT-01 |
| POST | /api/notifications/read-all | 회원 | 본문 없음 | 204. 목록에 보이는 본인의 안 읽은 알림을 모두 읽음으로 바꾼다 | | NOT-01 |
| GET | /api/push/public-key | 회원 | | 200 `PushPublicKey` | | NOT-03 |
| POST | /api/push/subscriptions | 회원 | `PushSubscriptionRequest` | 200 `NotificationSetting`. 같은 endpoint를 다시 보내면 키를 바꾸고 200이다. 6번째 구독이면 가장 먼저 만든 구독을 지운다 | INVALID_INPUT(field endpoint, p256dh, auth) | NOT-03 |
| POST | /api/push/subscriptions/unsubscribe | 회원 | `PushUnsubscribeRequest` | 204. 본인 구독만 지운다. 없는 endpoint도 204다 | INVALID_INPUT(field endpoint) | NOT-03 |
| GET | /api/members/me/notification-setting | 회원 | | 200 `NotificationSetting`. 행이 없으면 `pushEnabled` true | | NOT-03 |
| PATCH | /api/members/me/notification-setting | 회원 | `pushEnabled: boolean` | 200 `NotificationSetting` | INVALID_INPUT(field pushEnabled) | NOT-03 |

- 알림을 만드는 사건과 규칙은 REQUIREMENTS E-19다. 알림은 사건을 처리하는 서비스가 같은 트랜잭션에서 `NotificationService`로 만든다([ARCHITECTURE](ARCHITECTURE.md) "코드 구조" notification).
- 종류(`type`) 표. `jobPostId`는 SEEKER_POST_BLINDED, SEEKER_POST_UNBLINDED, SEEKER_POST_HIDDEN, GRADE_UP, GRADE_DOWN에서만 null이고 나머지 종류는 모두 채운다.

| type | 사건 | 받는 회원 | applicationId |
|---|---|---|---|
| APPLICATION_RECEIVED | 지원 (`POST /api/jobs/{id}/applications`) | 구인자 | 채움 |
| APPLICATION_ACCEPTED | 수락 | 작업자 | 채움 |
| APPLICATION_REJECTED | 거절 | 작업자 | 채움 |
| APPLICATION_CANCELED_BY_WORKER | 작업자의 지원 취소 (APPLIED·ACCEPTED) | 구인자 | 채움 |
| APPLICATION_CANCELED_BY_POSTER | 구인자의 지원 취소 (APPLIED·ACCEPTED). 공고 취소로 함께 취소된 지원은 아니다 | 작업자 | 채움 |
| REMAINING_DAYS_CANCELED | 작업자의 남은 날 취소 (`POST /api/applications/{id}/cancel-remaining`) | 구인자 | 채움 |
| JOB_CANCELED | 공고 취소 (`POST /api/jobs/{id}/cancel`) | 그때 APPLIED·ACCEPTED였던 지원의 작업자 전원. 그런 지원이 없으면 만들지 않는다 | null |
| JOB_HIDDEN | 관리자 공고 내리기 (`POST /api/admin/jobs/{id}/hide`) | 구인자 | null |
| JOB_HIDDEN_TO_WORKER | 관리자 공고 내리기에서 이의나 처리하지 않은 출근 신고가 있어 취소하지 않은 지원이 있을 때 | 그 지원의 작업자마다 | null |
| QUESTION_RECEIVED | 문의 등록 | 구인자 | null |
| QUESTION_ANSWERED | 문의의 첫 답변(답변이 없던 문의에 답변). 답변 수정은 만들지 않는다 | 질문자 | null |
| SETTLEMENT_PAID | 지급 완료 (`POST /api/settlements/{id}/paid`) | 작업자 | 채움 |
| ATTENDANCE_NO_SHOW | 구인자의 노쇼 처리 (`PATCH /api/schedules/{id}/attendance`의 NO_SHOW) | 작업자 | 채움 |
| ATTENDANCE_DISPUTED | 노쇼 이의 제기 (`POST /api/schedules/{id}/dispute`) | 구인자 | 채움 |
| DISPUTE_RESULT_TO_POSTER | 이의 판정 (인정·기각) | 구인자 | 채움 |
| DISPUTE_RESULT_TO_WORKER | 이의 판정 (인정·기각) | 작업자 | 채움 |
| OFFER_RECEIVED | 일 제안 (`POST /api/seeker-posts/{id}/offers`, `POST /api/favorite-workers/{workerId}/offers`) | 구직자 | null |
| OFFER_CANCELED | 구인자의 제안 철회 (`POST /api/offers/{id}/cancel`). SYSTEM 취소는 만들지 않는다 | 구직자 | null |
| OFFER_ACCEPTED | 제안 수락 (`POST /api/offers/{id}/accept`) | 구인자 | 채움(수락으로 만든 지원) |
| OFFER_DECLINED | 제안 거절 (`POST /api/offers/{id}/decline`) | 구인자 | null |
| BACKFILL_ACCEPTED_TO_WORKER | 자동 승계(E-28)로 수락된 지원. 지원마다 한 건 (`POST /api/applications/{id}/cancel`이 ACCEPTED 지원을 취소한 트랜잭션) | 승계된 지원의 작업자 | 채움(승계된 지원) |
| BACKFILL_ACCEPTED_TO_POSTER | 자동 승계로 한 건 이상 수락된 취소. 취소 한 번에 한 건이고 건수를 문구에 넣는다 | 그 공고의 구인자 | null |
| APPLICATION_EXPIRED | 일 배치 EXPIRE_APPLICATIONS, RETRY_EXPIRE_APPLICATIONS. 응답 기한이 지나고 고른 날짜마다 자리가 있어 SYSTEM 취소한 APPLIED 지원(대기 지원 제외, REQUIREMENTS E-31). 지원마다 한 건 | 작업자 | 채움 |
| APPLICATION_RECRUITING_CLOSED | 일 배치 CLOSE_RECRUITING. 첫 작업일이 지난 공고에 남아 SYSTEM 취소한 APPLIED 지원(대기 지원 포함, REQUIREMENTS E-14). 지원마다 한 건이고 APPLICATION_EXPIRED를 받은 지원에는 만들지 않는다 | 작업자 | 채움 |
| AUTO_ATTENDANCE_SOON | 일 배치 ATTENDANCE_NOTICE. 마지막 작업일 + 2일 = targetDate이고 PENDING 근무가 남은 ACCEPTED 지원. 같은 지원에 이 종류 알림이 이미 있거나 targetDate가 어제보다 앞이면 만들지 않는다 | 구인자 | 채움 |
| AUTO_ATTENDED | 일 배치 AUTO_ATTENDANCE가 AUTO_ATTENDANCE_SOON이 없는 지원의 PENDING 근무를 자동 출근 처리했다. 지원마다 한 행 | 구인자 | 채움 |
| JOB_BLINDED | 글 신고 접수(`POST /api/reports`)로 공고가 임시로 가려짐 (REQUIREMENTS E-33) | 구인자 | null |
| JOB_UNBLINDED | 가려진 공고를 다시 보이게 함. 관리자(`POST /api/admin/jobs/{id}/unblind`)와 일 배치 RESTORE_BLINDED | 구인자 | null |
| SEEKER_POST_BLINDED | 글 신고 접수로 구직 글이 임시로 가려짐 (REQUIREMENTS E-33) | 구직 글 작성자 | null |
| SEEKER_POST_UNBLINDED | 가려진 구직 글을 다시 보이게 함. 관리자(`POST /api/admin/seeker-posts/{id}/unblind`)와 일 배치 RESTORE_BLINDED | 구직 글 작성자 | null |
| SEEKER_POST_HIDDEN | 관리자 구직 글 내리기 (`POST /api/admin/seeker-posts/{id}/hide`) | 구직 글 작성자 | null |
| GRADE_UP | 일 배치 GRADE가 등급을 올림 (REQUIREMENTS E-34) | 그 회원 | null |
| GRADE_DOWN | 일 배치 GRADE가 등급을 내림 (REQUIREMENTS E-34) | 그 회원 | null |
| WORK_REMINDER | 일 배치 REMIND_WORK. 작업일이 `targetDate + 2일`(오늘 기준 내일)인 날짜를 고른 ACCEPTED 지원마다. `dedupe_key`로 중복을 막는다 (REQUIREMENTS E-35) | 작업자 | 채움 |
| WEATHER_ALERT | 일 배치 ALERT_WEATHER. 작업 시간대 예보가 기준값 이상인 작업일마다(REQUIREMENTS E-38). `dedupe_key`로 중복을 막는다 | 구인자와 그 작업일을 고른 ACCEPTED 지원의 작업자 | 작업자는 채움, 구인자는 null |

- 외부로 보내는 종류(REQUIREMENTS E-35)는 다음 23개다. APPLICATION_RECEIVED, APPLICATION_ACCEPTED, APPLICATION_REJECTED, APPLICATION_CANCELED_BY_WORKER, APPLICATION_CANCELED_BY_POSTER, REMAINING_DAYS_CANCELED, JOB_CANCELED, JOB_HIDDEN, JOB_HIDDEN_TO_WORKER, SEEKER_POST_HIDDEN, SETTLEMENT_PAID, ATTENDANCE_NO_SHOW, ATTENDANCE_DISPUTED, DISPUTE_RESULT_TO_POSTER, DISPUTE_RESULT_TO_WORKER, OFFER_RECEIVED, OFFER_ACCEPTED, BACKFILL_ACCEPTED_TO_WORKER, APPLICATION_EXPIRED, APPLICATION_RECRUITING_CLOSED, AUTO_ATTENDANCE_SOON, WORK_REMINDER, WEATHER_ALERT. 나머지 종류는 서비스 안에만 둔다. 일 배치가 만드는 외부 종류(AUTO_ATTENDANCE_SOON, APPLICATION_EXPIRED, APPLICATION_RECRUITING_CLOSED, WORK_REMINDER, WEATHER_ALERT)는 푸시가 그날 09:00부터 간다.
- 푸시 구독과 수신 설정은 USER만 호출한다. 푸시 메시지의 본문은 `NotificationItem.message`와 같고 누르면 `/my/notifications`가 열린다. 구독 endpoint와 키는 응답에 돌려주지 않는다.
- 받는 회원의 상태(정지·탈퇴)는 보지 않고 만든다.
- 공고를 내리면 함께 취소된 지원의 작업자는 공고 취소와 같은 JOB_CANCELED를 받고, 구인자는 JOB_HIDDEN을 받는다. 이의나 처리하지 않은 출근 신고가 있어 취소하지 않은 지원의 작업자는 JOB_CANCELED 대신 JOB_HIDDEN_TO_WORKER를 받는다. 구직 글을 내리면 작성자가 SEEKER_POST_HIDDEN을 받는다.

## 관리자
권한은 모두 관리자. 일반회원이 호출하면 403 FORBIDDEN.

### 회원 · 등급
| 메서드 | 경로 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|
| GET | /api/admin/members | `keyword?(이름·이메일, 부분 일치, 대소문자 무시: 이름은 컬럼 collation, 이메일은 keyword 소문자화), status?, gradeCode?, memberType?, resetRequested?: boolean(true는 재설정 요청이 있는 회원, false는 없는 회원), page, size` | 200 `PageResponse<MemberAdminDetail>` (목록에서는 `activity`가 null, id 내림차순) | | MEM-06 |
| GET | /api/admin/members/{id} | | 200 `MemberAdminDetail` (activity 포함) | FORBIDDEN(같은 출처가 아님, "접근 기록") | MEM-06 |
| POST | /api/admin/members | `email, password, name, phone, regionCode?` (가입과 같은 검증), `memberType: USER\|ADMIN`, `reason` (검증은 REQUIREMENTS 6절) | 201 `MemberAdminDetail` (USER는 SPROUT, ADMIN은 gradeCode null) | DUPLICATE(field email), SERVICE_UNAVAILABLE(503) | MEM-07, 08 |
| PATCH | /api/admin/members/{id} | `name?, phone?, regionCode?, reason` | 200 `MemberAdminDetail` | INVALID_STATE(탈퇴 회원) | MEM-06, 08 |
| POST | /api/admin/members/{id}/suspend | `reason` | 200 `MemberAdminDetail` (SUSPENDED) | INVALID_STATE(ADMIN 회원, ACTIVE 아님) | MEM-06, 08 |
| POST | /api/admin/members/{id}/resume | `reason` | 200 `MemberAdminDetail` (ACTIVE) | INVALID_STATE(SUSPENDED 아님) | MEM-06, 08 |
| POST | /api/admin/members/{id}/withdraw | `reason` | 200 `MemberAdminDetail` (WITHDRAWN) | INVALID_STATE(ADMIN 회원, 이미 탈퇴), WITHDRAW_BLOCKED(MEM-05) | MEM-06, 08 |
| POST | /api/admin/members/{id}/reset-password | `reason` | 200 `TemporaryPassword` | INVALID_STATE(ADMIN 회원, 탈퇴 회원), SERVICE_UNAVAILABLE(503) | MEM-11, 08 |
| DELETE | /api/admin/members/{id}/password-reset-request | `reason` | 204 | INVALID_STATE(재설정 요청이 없음. ADMIN·탈퇴 회원·이미 처리된 요청 포함) | MEM-12, 08 |
| POST | /api/admin/otp | | 200 `OtpSetup`. 본인의 등록 중 비밀값을 부를 때마다 새로 만들어 `otp_pending_secret`에 덮어쓴다. 앞서 받은 설정 키는 무효가 된다 | INVALID_STATE(이미 인증 앱을 등록함, 본인이 ACTIVE가 아님) | MEM-13 |
| POST | /api/admin/otp/confirm | `code`(숫자 6자리) | 204. 등록 중 비밀값으로 확인한 뒤 `otp_secret`으로 옮기고 `otp_pending_secret`을 NULL로, `otp_last_step`을 맞은 간격으로 쓴다. 커밋 뒤 이 요청의 세션에 등록 필요 없음을 담는다 | INVALID_INPUT(field code. 형식이 아니거나 인증번호가 틀림), INVALID_STATE(이미 등록함, 등록 중이 아님, 본인이 ACTIVE가 아님) | MEM-13 |
| GET | /api/admin/members/{id}/history | `page, size` | 200 `PageResponse<MemberHistoryItem>` (최신순) | | MEM-08 |
| PUT | /api/admin/members/{id}/grade | `gradeCode`, `reason`, `lockedUntil: date` | 200 `MemberAdminDetail` | INVALID_INPUT(field lockedUntil: 오늘 이하 또는 9999-12-31 뒤, REQUIREMENTS 6절 날짜 규칙 / field gradeCode: `grade_policy`에 없는 코드), INVALID_STATE(ADMIN 회원, 탈퇴 회원) | GRD-03, MEM-08 |

- 관리자 API의 `reason`은 REQUIREMENTS 6절 처리 사유 규칙을 따른다.
- 등급 지정(`PUT .../grade`)과 등급 기준 API는 grade 패키지(`GradeAdminController`)가 처리한다. 응답은 `MemberAdminDetail`이다. 등급 지정은 `grade_history`(MANUAL)와 `member_history`(GRADE)를 함께 남긴다. 등급 재산정 배치는 `member_history`를 남기지 않는다.
- 정지의 효과는 E-05, 탈퇴 처리의 조건과 효과는 MEM-05, E-12, E-15다.
- 관리자 회원 등록(`POST /api/admin/members`)은 동의 필드를 받지 않고 두 동의 시각을 NULL로 둔다.
- 임시 비밀번호 발급(`reset-password`): 서버가 임시 비밀번호를 만들어(형식은 [ARCHITECTURE](ARCHITECTURE.md) "설정값") BCrypt 해시로 `member.password`를 바꾸고 `credential_version`을 1 올린다. 커밋 뒤 그 회원의 로그인 실패와 현재 비밀번호 확인(비밀번호 변경·탈퇴) 실패를 모든 IP에서 지운다. `member_history`에 PASSWORD_RESET을 남긴다(changes는 NULL). 평문은 이 응답 본문에만 담고 로그·이력·예외 메시지에 넣지 않는다. 커밋 뒤 대상 회원의 세션을 모두 `SessionRegistry`로 만료한다. 만료가 실패했거나 발급과 겹친 로그인이 커밋 뒤에 세션을 만들었어도 그 세션은 옛 `credential_version`을 담아 다음 요청이 401 UNAUTHORIZED다. 정지(SUSPENDED) 회원에게도 발급할 수 있다. 잠금은 다른 관리자 처리와 같다([ARCHITECTURE](ARCHITECTURE.md) "동시성"의 `lockMixed`). 같은 UPDATE로 `password_reset_requested_at`을 NULL로 한다(요청이 없던 회원도 같다). 같은 UPDATE로 `password_change_required`를 TRUE, `temporary_password_expires_at`을 지금 + 24시간으로 한다. 그 회원은 로그인 뒤 비밀번호를 바꿔야 다른 API를 쓸 수 있다.
- 재설정 요청(`POST /api/auth/password-reset-request`): CSRF 토큰이 필요한 비로그인 요청이다(위 "인증"). 이메일을 정규화해 status ACTIVE 또는 SUSPENDED인 USER 한 행만 `password_reset_requested_at`을 지금 시각으로 UPDATE한다. 이미 있으면 덮어쓴다. 일치하는 행이 없으면(없는 이메일, ADMIN, 탈퇴 회원) 아무것도 바꾸지 않는다. 두 경우 모두 204다. 이메일로 찾은 회원 한 행을 FOR UPDATE로 잠그고 다시 읽은 값으로 대상인지 확인한 뒤 id로 UPDATE한다([ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"). 메일을 보내지 않고 IP별 요청 제한(ARCHITECTURE "설정값")만 받는다.
- 요청 무시(`DELETE .../password-reset-request`): `lockMixed`(대상 FOR UPDATE, 관리자 FOR SHARE) 뒤 `password_reset_requested_at`이 NULL이면 409 INVALID_STATE다. 아니면 NULL로 바꾸고 `member_history`에 RESET_DISMISS와 reason을 남긴다(changes는 NULL). 없는 회원은 404, 사유가 없으면 400 INVALID_INPUT(field reason)이다.
- 탈퇴 처리(`withdraw`, 본인 탈퇴 포함)는 비식별 처리와 같은 UPDATE에서 `password_reset_requested_at`을 NULL로 한다.
- 상세의 `activity` 필드는 "공통 DTO"의 `MemberAdminDetail` 정의를 따른다. 최근 90일과 평균 평점의 기준은 REQUIREMENTS 3절 산정 기준이다.

### 공고 · 공통코드
| 메서드 | 경로 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|
| GET | /api/admin/jobs | `status?(OPEN\|CLOSED\|COMPLETED\|CANCELED\|HIDDEN), keyword?(제목), blinded?: boolean, page, size` | 200 `PageResponse<JobSummary>` (모든 상태, 최신순. `blinded=true`면 아래 "다시 보이기" 문단의 목록) | | JOB-04, RPT-09 |
| GET | /api/admin/jobs/{id} | | 200 `JobDetail` | | JOB-04 |
| POST | /api/admin/jobs/{id}/hide | `reason` (REQUIREMENTS 6절 처리 사유) | 200 `JobDetail` (HIDDEN, hiddenReason 포함) | NOT_FOUND, INVALID_STATE(OPEN·CLOSED 아님, 오늘 > 마지막 작업일) | JOB-04 |
| POST | /api/admin/jobs/{id}/unblind | 본문 없음 | 200 `JobDetail` (`blindedAt` null) | NOT_FOUND, INVALID_STATE(가려지지 않음, HIDDEN) | RPT-09 |
| GET | /api/admin/seeker-posts | `status?, keyword?(제목), blinded?: boolean, page, size` | 200 `PageResponse<SeekerPostSummary>` (모든 상태, 최신순. 작성자 상태·차단 조건 없음. `blinded=true`면 아래 "다시 보이기" 문단의 목록) | | SEK-05, RPT-09 |
| POST | /api/admin/seeker-posts/{id}/unblind | 본문 없음 | 200 `SeekerPostDetail` (`blindedAt` null) | NOT_FOUND, INVALID_STATE(가려지지 않음, HIDDEN) | RPT-09 |
| POST | /api/admin/seeker-posts/{id}/hide | `reason` (REQUIREMENTS 6절 처리 사유) | 200 `SeekerPostDetail` (HIDDEN, hiddenReason 포함) | NOT_FOUND, INVALID_STATE(OPEN·CLOSED 아님) | SEK-05 |
| DELETE | /api/admin/jobs/{id}/questions/{questionId} | | 204. 답변 여부와 무관하게 지운다 | NOT_FOUND(없는 문의, 그 공고의 문의가 아님, 지운 행이 0(경쟁한 삭제)) | JOB-06 |
| GET | /api/admin/codes/{groupCode} | 사용 안 함 포함 | 200 `CodeItem[]` | | ADM-01 |
| POST | /api/admin/codes/{groupCode} | `code`, `codeName`, `sortOrder` (검증은 REQUIREMENTS 6절) | 201 `CodeItem` | DUPLICATE(field code), INVALID_STATE(REPORT_REASON 그룹) | ADM-01 |
| PATCH | /api/admin/codes/{groupCode}/{code} | `codeName?, sortOrder?, useYn?: Y\|N` | 200 `CodeItem` | INVALID_STATE(REPORT_REASON 그룹) | ADM-01 |

공고 내리기는 `job_post` FOR UPDATE → 처리 관리자 `member` FOR SHARE 순서로 잠그고 이어서 공고 취소와 같은 순서를 따른다([ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"). `hidden_reason`, `hidden_by`, `hidden_at`을 채우고 공고 취소와 같은 `JobCanceledEvent`(사유는 내린 사유)를 발행한다. 그래서 APPLIED·ACCEPTED 지원 취소와 근무·정산 처리(E-16), OFFERED 제안의 SYSTEM 취소(E-26), 지원 작업자의 JOB_CANCELED 알림이 공고 취소와 같다. 구인자에게는 JOB_HIDDEN을 보낸다. 지원에 복사되는 취소 사유는 내린 사유다. 공고 취소와 달리 DISPUTED 근무나 이의 가능 근무, 오늘 코드 없이 출근을 신고한 PENDING 근무가 있는 지원이 있어도 409가 아니다. 그 ACCEPTED 지원은 취소하지 않고 근무도 그대로 두며 JOB_CANCELED도 보내지 않는다. 출근 처리, 이의 판정, 자동 출근이 원래대로 끝낸다(REQUIREMENTS E-21).

구직 글 내리기는 처리 관리자 `member` FOR SHARE → 구직 글 FOR UPDATE 순서로 잠근다(`hidden_by` FK, [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"). 그 글로 보낸 제안은 그대로 둔다(REQUIREMENTS E-26). 작성자에게 SEEKER_POST_HIDDEN을 보낸다. 관리자의 구직 글 상세는 `GET /api/seeker-posts/{id}`로 본다.

다시 보이기(unblind, REQUIREMENTS E-33)는 글 행만 FOR UPDATE로 잠근다. 관리자 `member`는 잠그지 않는다(다시 보이게 한 관리자 id를 저장하지 않는다). `blinded_at`이 NULL이거나 글이 HIDDEN이면 409 INVALID_STATE다. 통과하면 `blinded_at`을 NULL로, `blind_cleared_at`을 처리 시각으로 바꾸고 작성자에게 JOB_UNBLINDED·SEEKER_POST_UNBLINDED를 보낸다. 신고의 상태는 바꾸지 않는다. 가려진 글을 내리는 것은 기존 내리기 API 그대로다(`blinded_at`은 남는다). `blinded=true` 목록은 `blinded_at`이 있고 HIDDEN이 아닌 글만 가린 시각 오름차순(오래 기다린 글 먼저, 같으면 id 오름차순)으로 돌려주고 `status`·`keyword` 조건과 AND다. `blinded`가 없거나 false면 조건을 쓰지 않는다.

공통코드는 삭제하지 않고 `useYn=N`으로 끈다. REPORT_REASON은 조회만 가능하다.

관리자 화면의 문의 목록은 공개 API `GET /api/jobs/{id}/questions`를 쓴다(관리자는 모든 공고를 조회할 수 있다). 관리자의 문의 삭제는 알림을 만들지 않는다 (E-19).

### 신고 · 차단
| 메서드 | 경로 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|
| GET | /api/admin/reports | `status?, reasonType?, from?: date, to?: date, page, size`. from·to는 `created_at`의 날짜 조건이고 양 끝을 포함한다. 최대 기간은 REQUIREMENTS 6절 | 200 `PageResponse<ReportItem>` (최신순) | INVALID_INPUT(field to: from > to, 최대 기간 초과. field from·to: MySQL DATE 범위 밖. MVC) | RPT-04 |
| GET | /api/admin/reports/{id} | | 200 `ReportAdminDetail` | | RPT-04 |
| POST | /api/admin/reports/{id}/accept | `comment` (REQUIREMENTS 6절 처리 사유) | 200 `ReportAdminDetail` (ACCEPTED, `blockId`) | INVALID_STATE(RECEIVED 아님) | RPT-04, 05 |
| POST | /api/admin/reports/{id}/dismiss | `comment` (REQUIREMENTS 6절 처리 사유) | 200 `ReportAdminDetail` (DISMISSED) | INVALID_STATE(RECEIVED 아님) | RPT-04 |
| GET | /api/admin/blocks | `memberId?, active?: boolean, page, size`. memberId는 low·high 어느 쪽이든 맞으면 포함, 없는 회원이면 빈 목록 | 200 `PageResponse<BlockItem>` (최신순) | | RPT-07 |
| POST | /api/admin/blocks/{id}/release | `reason` | 200 `BlockItem` | INVALID_STATE(이미 해제) | RPT-07 |

- 신고 상세의 `pastReports`는 두 회원 사이의 다른 신고이고 지금 보는 신고는 넣지 않는다. `dealings`와 `pastReports`는 모두 최신순이다(`dealings`는 `appliedAt`, `pastReports`는 `createdAt` 내림차순).
- 승인의 효과는 RPT-05, E-11, E-12다. 같은 두 회원의 활성 차단이 이미 있으면 새로 만들지 않고 기존 차단을 `blockId`로 연결한다.

### 출근 이의
| 메서드 | 경로 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|
| GET | /api/admin/attendance-disputes | `status?, page, size` | 200 `PageResponse<AttendanceDisputeItem>` (이의를 낸 시각 최신순) | | APP-04 |
| GET | /api/admin/attendance-disputes/{id} | | 200 `AttendanceDisputeAdminDetail` | | APP-04 |
| POST | /api/admin/attendance-disputes/{id}/accept | `comment` (REQUIREMENTS 6절 처리 사유) | 200 `AttendanceDisputeAdminDetail` (ACCEPTED) | 아래 "이의 판정 판정 순서"의 INVALID_INPUT(field comment), NOT_FOUND, INVALID_STATE | APP-04 |
| POST | /api/admin/attendance-disputes/{id}/dismiss | `comment` (REQUIREMENTS 6절 처리 사유) | 200 `AttendanceDisputeAdminDetail` (DISMISSED) | 아래 "이의 판정 판정 순서"의 INVALID_INPUT(field comment), NOT_FOUND, INVALID_STATE | APP-04 |

- 인정하면 근무는 ATTENDED(`checked_by=ADMIN`), 기각하면 NO_SHOW(`checked_by=ADMIN`)이고 `checked_at`은 판정 시각이다. 효과는 REQUIREMENTS E-21이다.
- 이의 판정 판정 순서. 앞에서 걸린 오류 하나만 돌려준다. 잠금 절차는 [ARCHITECTURE](ARCHITECTURE.md) "경로별 잠금"의 이의 판정 행이다.
  1. 요청 검증. `comment`가 REQUIREMENTS 6절 처리 사유 규칙을 어기면 400 INVALID_INPUT(field comment).
  2. 잠그기 전 일반 SELECT에서 이의가 없으면 404 NOT_FOUND.
  3. 잠근 뒤 다시 읽은 이의가 RECEIVED가 아니면 409 INVALID_STATE.
  4. 통과하면 근무와 이의를 바꾸고, 지원이 E-10 종료 조건을 채우면 같은 트랜잭션에서 지원을 끝내고 `SettlementService#createFor`로 정산을 만든다. 구인자와 작업자에게 판정 결과 알림을 한 건씩 만든다(E-19).
- 회원 상태(정지)는 보지 않고 판정한다. ACCEPTED 근무가 있는 회원은 탈퇴하지 못하므로(MEM-05) 탈퇴 회원의 이의는 생기지 않는다.

### 접근 기록
| 메서드 | 경로 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|
| GET | /api/admin/access-logs | `action?: MEMBER_VIEW\|MEMBER_EXCEL\|SETTLEMENT_EXCEL, adminId?: long, page, size` | 200 `PageResponse<AccessLogItem>` (id 내림차순) | INVALID_INPUT(field action: 허용 목록 밖. MVC) | PRV-05 |

- 기록을 만드는 API는 이 표에 없다. 회원 상세, 회원·정산 엑셀 API가 성공할 때 같은 트랜잭션에서 남긴다(REQUIREMENTS E-40). 수정·삭제 API는 없다.
- 기록을 남기는 세 조회는 브라우저가 붙이는 `Sec-Fetch-Site` 헤더가 `same-origin`인 요청만 받는다. 값이 다르거나 헤더가 없으면 403 FORBIDDEN이고 기록하지 않는다. 밖의 링크나 주소창으로 연 요청이 관리자 이름으로 기록을 만들지 못하게 한다. 판정은 필터가 역할과 함께 하므로 비로그인은 401이다.
- 관리자 목록과 쓰기 응답의 `name`·`email`·`phone`, 변경 이력 `changes`의 같은 항목은 가린 값이다(REQUIREMENTS E-40, 6절 "가리기"). 아래 "통계 · 엑셀 · 배치"의 엑셀도 같다.

### 통계 · 엑셀 · 배치
| 메서드 | 경로 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|
| GET | /api/admin/stats | `from: date, to: date, regionCode?` (기간 규칙은 REQUIREMENTS 6절) | 200 `StatsRow[]` | INVALID_INPUT(field to: from > to, 기간 한도 초과. MVC / field regionCode: 없거나 비활성인 코드, "공통"의 공통코드 값 검사) | ADM-02 |
| GET | /api/admin/pending-counts | | 200 `{ reports, disputes, passwordResets, blindedJobs, blindedSeekerPosts }`. 값마다 `{ count: int; oldestAt?: datetime }`. 신고와 이의는 RECEIVED, 재설정은 요청 시각이 있는 회원, 가려진 글은 `blinded_at`이 있고 HIDDEN이 아닌 글이다(관리자 목록의 `blinded=true`와 같다). `oldestAt`은 신고와 이의는 접수 시각, 재설정은 요청 시각, 가려진 글은 가려진 시각 중 가장 이른 값이고 없으면 null이다 | | ADM-02 |
| GET | /api/admin/members/excel | 회원 검색 조건과 같음(`page`, `size`도 받아 같은 규칙으로 검증하지만 행 범위에는 쓰지 않는다. 조건에 맞는 행을 모두 내려준다) | 200 xlsx 다운로드 | INVALID_INPUT(회원 검색과 같음), FORBIDDEN(같은 출처가 아님, "접근 기록"), TOO_MANY_ROWS | ADM-03 |
| GET | /api/admin/stats/excel | stats와 같음 | 200 xlsx | INVALID_INPUT(stats와 같음), TOO_MANY_ROWS | ADM-03 |
| GET | /api/admin/settlements/excel | `from: date, to: date` (기간 기준은 REQUIREMENTS 6절 날짜 규칙) | 200 xlsx | INVALID_INPUT(field to: from > to. MVC), FORBIDDEN(같은 출처가 아님, "접근 기록"), TOO_MANY_ROWS | ADM-03 |
| POST | /api/admin/batch/daily | `targetDate: date` (`targetDate < 오늘`, REQUIREMENTS 6절) | 200 `BatchExecutionItem` (STARTED. Job 시작만 요청하고 끝나기를 기다리지 않는다. [ARCHITECTURE](ARCHITECTURE.md) "일 배치" 실행) | INVALID_INPUT(field targetDate), INVALID_STATE(실행 중인 일일 Job 있음, 날짜 무관) | BAT-01 |
| GET | /api/admin/batch/executions | `page, size` | 200 `PageResponse<BatchExecutionItem>` (최신순) | | BAT-01 |
| GET | /api/admin/batch/failed-dates | | 200 `BatchFailedDates` (어제까지 7일 중 마지막 실행이 FAILED인 기준일. 없으면 빈 배열) | | BAT-01 |

- 엑셀 행 한도는 REQUIREMENTS 6절이다. 넘으면 409 TOO_MANY_ROWS를 돌려주고 파일을 만들지 않는다. 한도 판정과 행 조회는 같은 조회로 한다(한도 + 1건까지 읽어 한도를 넘으면 409). 건수를 따로 세고 다시 읽으면 두 쿼리 사이에 늘어난 행이 잘린 채 200으로 나갈 수 있다. 통계 엑셀은 `AdminStatsService#getStats` 결과의 행 수로 판정한다(조회와 판정이 같은 결과다).
- 시트는 하나이고 이름은 파일 이름의 종류(`members`, `settlements`, `stats`)와 같다. 숫자 열(id, 금액, 건수, 매칭률)은 숫자 셀로 쓴다.
- 성공 응답에는 항상 `Content-Disposition: attachment; filename="farmlink-{종류}-{yyyyMMdd}.xlsx"`를 보낸다. 종류는 `members`, `settlements`, `stats`이고 날짜는 내려받은 날(오늘)이다. 프론트가 헤더를 읽지 못할 때 쓰는 기본 파일 이름도 같은 형식이다.
- 첫 행은 헤더이고 아래 열 이름을 그대로 쓴다. 행 순서는 같은 조건의 조회 API와 같다(회원은 id 내림차순, 통계는 StatsRow 순서, 정산은 `created_at` 내림차순). 날짜·일시 셀은 API와 같은 문자열 형식이고 값이 없으면 빈 칸이다.

| 엑셀 | 열 (순서대로) |
|---|---|
| 회원 | `id`, `email`, `name`, `role`(memberType), `status`, `grade`(gradeName, 관리자는 빈 칸), `region`(regionName), `createdAt`. `phone`은 넣지 않는다. `email`과 `name`은 REQUIREMENTS 6절 "가리기"대로 가려서 넣는다(REQUIREMENTS E-40) |
| 정산 | `SettlementItem` 필드 순서: `id`, `applicationId`, `jobTitle`, `posterId`, `posterName`, `workerId`, `workerName`, `dailyWage`, `workDays`, `amount`, `status`, `paidAt`, `createdAt`, `hourlyWage`, `workMinutes`(뒤의 두 열은 시급 공고만. 일당 공고는 빈 칸). `posterName`, `workerName`은 가려서 넣는다(REQUIREMENTS E-40) |
| 통계 | `StatsRow` 필드 순서: `month`, `regionCode`, `regionName`, `postedCount`, `headcountSum`, `acceptedCount`, `matchRate`, `applicationCount`, `settlementAmount` |
- 매칭률 정의는 E-09, 계산식과 반올림은 [ARCHITECTURE](ARCHITECTURE.md) "일 배치"의 STATS다.
- 배치 Step 이름(`steps[].name`)과 순서는 [ARCHITECTURE](ARCHITECTURE.md) "일 배치"의 Step 표다. 실행 규칙(재시작, 다시 실행)도 같은 절이다.

### 외부 알림 발송 현황
| 메서드 | 경로 | 요청 | 응답 | 오류 | 요구사항 |
|---|---|---|---|---|---|
| GET | /api/admin/push-outbox/summary | | 200 `OutboxSummary`. `send_after`가 지금부터 7일 전 이후인 행만 센다 | | NOT-05 |
| GET | /api/admin/push-outbox | `status?: PENDING\|SENT\|SKIPPED\|FAILED, page, size` | 200 `PageResponse<OutboxItem>` (`id` 내림차순). `status`가 없으면 FAILED만이 아니라 전체다 | INVALID_INPUT(field status) | NOT-05 |
| POST | /api/admin/push-outbox/{id}/retry | 본문 없음 | 200 `OutboxItem` (PENDING, `attemptCount` 0, `sendAfter`와 `nextAttemptAt` 지금, `lastError` null) | NOT_FOUND, INVALID_STATE(FAILED가 아님) | NOT-05 |

- 다시 보내기는 행 하나를 `UPDATE ... WHERE id = ? AND status = 'FAILED'`로 바꾼다. 영향 행이 0이면 행이 있는지 읽어 NOT_FOUND와 INVALID_STATE를 가른다. 발송 자체는 발송기가 다음 주기에 한다(REQUIREMENTS E-35).

## 상태 변경 규칙
상태 값과 전이(가능한 현재 상태, 주체, 조건)는 REQUIREMENTS 4절이 원본이다. 이 문서는 각 엔드포인트의 오류 칸에 전이 실패 응답만 적는다.

## 예시
### 가입 `POST /api/auth/signup`
```json
// 요청
{ "email": "farmer@example.com", "password": "farm1234", "name": "김농부", "phone": "010-1234-5678", "regionCode": "46",
  "agreeTerms": true, "agreePrivacy": true }
// 201
{ "id": 12, "email": "farmer@example.com", "name": "김농부", "phone": "010-1234-5678",
  "regionCode": "46", "regionName": "전남", "memberType": "USER", "status": "ACTIVE",
  "gradeCode": "SPROUT", "gradeName": "새싹", "gradeLockedUntil": null,
  "createdAt": "2026-12-07T09:30:00+09:00" }
// 409
{ "code": "DUPLICATE", "message": "이미 가입된 이메일입니다.", "fieldErrors": [{ "field": "email", "message": "이미 가입된 이메일입니다." }] }
```

### 공고 등록 `POST /api/jobs`
```json
// 요청
{ "title": "사과 수확 일손 구합니다", "regionCode": "47", "cropCode": "FRUIT", "workTypeCode": "HARVEST",
  "workDetail": "사과 수확", "address": "경북 안동시 임동면 사과로 12", "startTime": "08:00",
  "headcount": 3, "dailyWage": 120000, "description": "점심 제공",
  "workDates": ["2026-12-10", "2026-12-11", "2026-12-14"] }
// 201 (JobDetail, 일부 생략)
{ "id": 101, "title": "사과 수확 일손 구합니다", "status": "OPEN", "headcount": 3, "remainingHeadcount": 3,
  "dailyWage": 120000, "firstWorkDate": "2026-12-10", "lastWorkDate": "2026-12-14", "workDayCount": 3,
  "workDates": ["2026-12-10", "2026-12-11", "2026-12-14"], "files": [],
  "poster": { "id": 12, "name": "김농부", "gradeCode": "SPROUT", "avgRating": null, "completedCount": 0 } }
// 400 (작업일 위반)
{ "code": "INVALID_INPUT", "message": "입력값이 올바르지 않습니다.",
  "fieldErrors": [{ "field": "workDates", "message": "작업일 범위를 벗어났습니다. 등록 가능한 날짜를 다시 고르세요." }] }
```

공고 등록 요청 키 (REQUIREMENTS 6절 "공고 등록 요청 키")
본문의 MVC 요청 검증(필수·길이·형식, 400 INVALID_INPUT)은 이 판정보다 먼저다. 이미 처리한 키라도 본문이 요청 검증에 걸리면 400이다.
1. 헤더 `Idempotency-Key`가 없으면 아래를 건너뛰고 보통 등록이다. 있으면 영문자·숫자·`-` 1~64자가 아닐 때 400 INVALID_INPUT, field `Idempotency-Key`, 메시지 "요청 키 형식이 올바르지 않습니다. 화면을 새로 고친 뒤 다시 등록하세요."이다.
2. 같은 회원의 같은 키(대소문자를 가린다) 공고를 일반 SELECT로 찾고, 있으면 서비스 검증(작업일, 공통코드)·회원 잠금·하루 한도 없이 그 공고를 지금 상태(사진 포함, 작성자가 보는 상세)로 201 `JobDetail`로 돌려준다. 찾은 뒤 상세나 작업일을 읽기 전에 그 공고가 지워졌으면 없는 것과 같다.
3. 없으면 보통 등록 순서대로 판정하고 키를 담아 INSERT한다. 같은 키의 다른 요청이 먼저 INSERT했으면 이 INSERT는 그 요청이 끝날 때까지 기다린다. 그 요청이 커밋하면 유일 인덱스에서 실패하고, 이 요청은 먼저 생긴 공고를 201로 돌려준다. 그 요청이 롤백하면 이 요청이 공고를 만든다. 하루 한도가 한 건 남은 회원의 같은 키 요청 둘이 모두 2를 지나면, 늦게 건수를 센 쪽은 429 DAILY_LIMIT일 수 있다(공고는 하나다). 유일 인덱스에서 실패한 뒤 먼저 생긴 공고가 그새 지워졌으면 500 INTERNAL_ERROR다.

### 공고 검색 `GET /api/jobs?regionCode=47&cropCode=FRUIT&dateFrom=2026-12-10&minWage=100000&sort=wageDesc&page=0&size=20`
```json
{ "content": [
    { "id": 101, "title": "사과 수확 일손 구합니다", "regionCode": "47", "regionName": "경북",
      "cropCode": "FRUIT", "cropName": "과수", "workTypeCode": "HARVEST", "workTypeName": "수확", "workDetail": "사과 수확",
      "firstWorkDate": "2026-12-10", "lastWorkDate": "2026-12-14", "workDayCount": 3,
      "dailyWage": 120000, "headcount": 3, "remainingHeadcount": 2, "status": "OPEN",
      "posterId": 12, "posterName": "김농부", "posterGradeCode": "GOOD",
      "createdAt": "2026-12-07T09:40:00+09:00" } ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1 }
```

### 수락 `POST /api/applications/{id}/accept`
```json
// 200
{ "id": 301, "status": "ACCEPTED", "canceledBy": null,
  "appliedAt": "2026-12-08T10:00:00+09:00", "decidedAt": "2026-12-08T11:00:00+09:00",
  "canceledAt": null, "finishedAt": null,
  "workDates": ["2026-12-10", "2026-12-14"],
  "job": { "id": 101, "title": "사과 수확 일손 구합니다", "status": "OPEN", "firstWorkDate": "2026-12-10", "lastWorkDate": "2026-12-14", "dailyWage": 120000 },
  "applicant": { "id": 20, "name": "이일꾼", "gradeCode": "NORMAL", "avgRating": 4.2, "completedCount": 5, "noShowCount90d": 0 },
  "reviewable": false, "myReviewWritten": false }
// 409 (인원 마감)
{ "code": "HEADCOUNT_FULL", "message": "모집 인원이 마감되었습니다.", "fieldErrors": [] }
// 409 (날짜 중복)
{ "code": "SCHEDULE_CONFLICT", "message": "작업자가 같은 날짜에 이미 수락된 근무가 있습니다.", "fieldErrors": [] }
```

### 지원 `POST /api/jobs/{id}/applications`
```json
// 요청 (공고 작업일 12/10, 12/11, 12/14 중 이틀)
{ "workDates": ["2026-12-10", "2026-12-14"] }
// 201 (ApplicationItem, 일부 생략)
{ "id": 301, "status": "APPLIED", "workDates": ["2026-12-10", "2026-12-14"], "reviewable": false, "myReviewWritten": false }
// 400 (공고의 작업일이 아닌 날짜)
{ "code": "INVALID_INPUT", "message": "입력값이 올바르지 않습니다.",
  "fieldErrors": [{ "field": "workDates", "message": "공고의 작업일이 아닌 날짜가 있습니다. 날짜를 다시 고르세요." }] }
```

### 출근 체크 `PATCH /api/schedules/{id}/attendance`
```json
// 요청
{ "attendance": "ATTENDED" }
// 200 (마지막 날 처리로 지원이 완료됨)
{ "schedule": { "id": 901, "applicationId": 301, "workDate": "2026-12-14", "attendance": "ATTENDED",
                "checkedAt": "2026-12-14T17:10:00+09:00", "checkedBy": "POSTER" },
  "applicationStatus": "COMPLETED", "settlementId": 77 }
// 409 (오늘 < 작업일)
{ "code": "INVALID_STATE", "message": "작업일 당일부터 출근을 처리할 수 있습니다.", "fieldErrors": [] }
```

### 신고 승인 `POST /api/admin/reports/{id}/accept`
```json
// 요청
{ "comment": "노쇼 이력과 신고 내용이 일치해 승인합니다." }
// 200 (ReportAdminDetail, 일부 생략)
{ "id": 40, "status": "ACCEPTED", "reasonType": "NO_SHOW", "reasonName": "노쇼",
  "reporter": { "id": 12, "name": "김농부", "gradeCode": "GOOD" },
  "target": { "id": 20, "name": "이일꾼", "status": "ACTIVE", "gradeCode": "NORMAL" },
  "admin": { "id": 1, "name": "관리자" }, "adminComment": "노쇼 이력과 신고 내용이 일치해 승인합니다.",
  "blockId": 9, "processedAt": "2026-12-15T10:00:00+09:00",
  "dealings": [{ "applicationId": 301, "jobPostId": 101, "jobTitle": "사과 수확 일손 구합니다", "reporterRole": "POSTER", "status": "NO_SHOW", "appliedAt": "2026-12-08T10:00:00+09:00", "noShowDays": 3 }],
  "pastReports": [] }
```
