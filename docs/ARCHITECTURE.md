# 아키텍처

## 구성
```mermaid
flowchart LR
    browser[브라우저] --> nginx[nginx<br/>정적 파일, 프록시, TLS]
    nginx -->|/api/| app[Spring Boot 8080]
    app -->|MyBatis| db[(MySQL 8.4)]
    app --> files[(사진 볼륨)]
    app -->|Web Push| push[브라우저 푸시 서비스]
    app -->|단기예보| kma[기상청 API]
```

- 외부 진입점은 nginx 하나다. backend는 호스트의 `127.0.0.1:8080`에만 열고 MySQL은 열지 않는다.
- 접속 주소는 운영이 `https://<도메인>`, 나머지 환경이 `http://localhost`다. 운영 구성은 [배포](DEPLOY.md)에 있다.
- 컨테이너는 비루트로 돈다. 모든 서비스에 healthcheck가 있고, backend가 healthy일 때 nginx가 시작한다.
- 모든 컨테이너에 `no-new-privileges`와 `cap_drop: ALL`을 준다. mysql만 `CHOWN`, `DAC_OVERRIDE`, `SETGID`, `SETUID`를 돌려준다. 이미지가 root로 시작해 데이터 폴더의 소유자를 맞춘 뒤 mysql 계정으로 바꾸기 때문이다. nginx는 응답과 오류 화면에 버전을 적지 않는다(`server_tokens off`).
- backend는 하나만 띄운다. 일 배치의 실행 중 확인이 한 프로세스를 전제로 한다. 이유는 아래 [서버 구성](#서버-구성)에 있다.

## 기술 선택
| 선택 | 버린 안 | 이유와 대가 | 다시 볼 조건 |
|---|---|---|---|
| MyBatis | JPA | SQL을 직접 쓴다. 잠금 조회, 인덱스 힌트, 묶음 쓰기가 매퍼 XML에 그대로 보인다. SQL 작성 능력을 보이려는 목적도 있다. 대가로 객체 매핑과 반복 코드를 직접 쓴다 | 정해 둔 조건이 없다 |
| 서버 세션과 쿠키 | JWT | 서버가 한 대이고 화면과 API의 출처가 같아 단순하다. 정지, 탈퇴, 비밀번호 변경 때 바로 끊을 수 있다. 대가로 backend를 다시 띄우면 모두 다시 로그인한다 | backend를 두 대 이상으로 늘릴 때. 세션을 공유 저장소로 옮긴다 |
| MySQL 행 잠금과 유니크 제약 | Redis 분산 잠금, 낙관적 잠금 | DB가 하나라 행 잠금으로 충분하다. 수락 인원과 근무를 같은 트랜잭션에서 바꾼다. 대가로 같은 공고의 요청은 줄을 선다 | DB를 여러 대로 나눌 때 |
| Redis를 쓰지 않음 | 공유 저장소와 분산 잠금을 미리 두기 | backend가 한 대라 메모리와 DB로 충분하다. 넣으면 비용과 운영할 것이 는다 | backend를 두 대 이상으로 늘릴 때. 세션과 회원마다의 업로드 상한부터 옮긴다 |
| 발송 대기 테이블(outbox) | Kafka, SQS 같은 메시지 큐 | 알림과 발송 대기를 같은 트랜잭션에 저장해 커밋 직후 서버가 멈춰도 푸시가 남는다. 같은 알림을 두 번 보낼 수 있어 기기에서 하나로 합친다 | 한 번에 보낼 알림이 3만 건을 넘을 때. 비동기 발송을 먼저 본다 |
| 서버 한 대, 단일 애플리케이션 | 여러 서버, 서비스 분리 | 한 사람이 만들고 운영한다. 비용이 적다. 대가로 배포하는 동안 요청을 받지 못한다 | 무중단 배포나 서버 증설이 필요할 때 |
| Spring Batch | `@Scheduled`만 쓰기 | 실행 이력, 실패한 단계부터 다시 시작, 묶음 처리를 갖췄다. 지금 데이터 규모에 성능 때문에 꼭 필요한 것은 아니다 | 정해 둔 조건이 없다 |

설정값과 구현에서 버린 안은 아래 [Invariants & Rejected Alternatives](#invariants--rejected-alternatives)에 있다.

## 엣지의 역할
nginx는 여덟 가지만 한다. 정적 파일, `/api/` 프록시, backend가 권한을 확인한 사진 보내기, 요청 크기 한도, 로그인·가입·비밀번호 변경·탈퇴·비밀번호 재설정 요청의 IP별 요청 제한, IP마다 동시에 처리하는 요청 수 제한, 응답하지 않는 backend를 503 JSON으로 바꾸기, `/healthz`다. 운영에서는 TLS 종단, 인증서 발급 확인, HTTPS 리다이렉트를 더한다. 경로와 Host 검사는 서블릿 필터가 맡는다. 같은 검사를 두 곳에 두면 어느 쪽이 막았는지 알기 어렵고 규칙이 어긋난다.

- 요청 본문을 다 받은 뒤 backend에 연결한다. 천천히 올리는 연결이 요청 스레드를 쥐지 않는다.
- `/api/`의 JSON은 압축한다. CSRF 토큰과 다른 회원의 연락처를 담는 응답은 압축하지 않는다. 압축한 크기로 내용을 추측하는 공격(BREACH)을 막는다.
- 연결 수와 버퍼 크기를 고른 이유는 아래 [엣지](#엣지)에 있다.

## 계층별 보안 책임
한 위협은 한 계층이 책임진다. 오류 코드의 응답 형식은 [API](API.md)에 있다.

| 위협·검사 | 책임 계층 | 응답 | 구현 위치 |
|---|---|---|---|
| 평문 HTTP 접근 (prod만) | 엣지(nginx) | 301 → `https://$host$request_uri` (ACME·`/healthz` 제외) | `deploy/nginx.prod.conf` |
| 요청 전체 크기 초과 | 엣지(nginx) | 413 PAYLOAD_TOO_LARGE | `client_max_body_size` |
| 한 IP가 동시에 처리하는 요청이 한도를 넘음 | 엣지(nginx) | 429 TOO_MANY_REQUESTS | `limit_conn` |
| 한 IP의 로그인·가입·비밀번호 변경·탈퇴·비밀번호 재설정 요청이 요청 제한을 넘음 | 엣지(nginx) | 429 TOO_MANY_REQUESTS | `limit_req` |
| 비밀번호 해시 계산이 밀림, 그 종류의 자리가 참 | 서비스 | 503 SERVICE_UNAVAILABLE | `PasswordHasher` |
| backend 무응답, backend로 가는 연결 100개 초과, nginx가 만든 500 | 엣지(nginx) | 503 SERVICE_UNAVAILABLE | `error_page 500 502 503 504`, `max_conns` |
| 경로 정규화, 이상 경로(`;`, 인코딩된 `\`·`.`·`%`, `..`, `//`, 비출력 문자), 허용하지 않는 HTTP 메서드 이름 | 서블릿 필터 | 400 INVALID_INPUT | `StrictHttpFirewall` + `RequestRejectedHandler` |
| 허용하지 않는 Host | 서블릿 필터 | 400 INVALID_INPUT | `StrictHttpFirewall#setAllowedHostnames`(설정값 `farmlink.allowed-hosts`) |
| CSRF 토큰 없음·불일치 | 서블릿 필터 | 403 CSRF_INVALID | `CsrfFilter` + `AccessDeniedHandler` |
| 미인증, 세션 만료 | 서블릿 필터 | 401 UNAUTHORIZED | `AuthenticationEntryPoint`, `ConcurrentSessionFilter`의 `expiredSessionStrategy` |
| 정지·탈퇴 회원의 남은 세션 | 서블릿 필터 | 401 UNAUTHORIZED (세션 무효화) | `MemberStatusFilter`(`common/security`, 인증 필터 뒤). 인증된 요청마다 `MemberStatusReader`로 회원 상태와 `credential_version`을 PK로 읽어 ACTIVE가 아니거나 세션의 `LoginMember.credentialVersion`과 다르면 세션을 무효화한다. 본인 비밀번호 변경이 커밋되고 세션을 고치기 전이면 세션 잠금(`WebUtils.getSessionMutex`)을 기다려 고친 세션으로 이어 간다. 세션 만료 리스너가 실패했을 때의 보완 수단이고 요청 시작 시점의 회원 상태 검사 위치다. 트랜잭션 안에서 경쟁하는 상태 검사(API 지원 검사 순서 2, "경로별 잠금")는 서비스가 하고 409 INVALID_STATE를 낸다 |
| 비밀번호를 바꿔야 하는 세션 | 서블릿 필터 | 403 PASSWORD_CHANGE_REQUIRED (세션 유지) | 같은 `MemberStatusFilter`가 위 검사를 통과한 요청 중 `LoginMember.passwordChangeRequired`가 참이고 허용 목록(API "인증 · 회원"의 비밀번호 변경 강제) 밖이면 막는다. 허용 목록(CSRF 토큰, health, 로그인, 내 정보 조회, 비밀번호 변경)은 `SecurityConfig`가 만들어 넘긴다. 로그아웃은 `LogoutFilter`가 먼저 처리한다. 공개 엔드포인트도 막는다. DB를 더 읽지 않는다 |
| 인증 앱을 등록해야 하는 관리자 세션 | 서블릿 필터 | 403 OTP_SETUP_REQUIRED (세션 유지) | 같은 `MemberStatusFilter`가 비밀번호 변경 강제 다음에 `LoginMember.otpSetupRequired`를 본다. 허용 목록(CSRF 토큰, health, 로그인, 내 정보 조회, 인증 앱 등록 시작·확인)은 `SecurityConfig`가 만들어 넘긴다. DB를 더 읽지 않는다 |
| 역할 불일치(URL 규칙) | 서블릿 필터 | 403 FORBIDDEN | `authorizeHttpRequests` + `AccessDeniedHandler` |
| 입력 검증(본문 `@Valid`, 메서드 파라미터 검증), 깨진 JSON, 타입 불일치, 필수 파라미터·헤더·multipart part 누락, 받아들일 수 없는 `Accept`, 인코딩이 깨졌거나 1,000개를 넘는 매개변수 | MVC | 400 INVALID_INPUT. field는 본문 필드 이름, 또는 파라미터·경로 변수·헤더·part 이름(깨진 JSON, `Accept`, 읽지 못한 매개변수는 빈 배열). 타입 불일치의 `fieldErrors[].message`는 "형식이 맞지 않습니다. 값을 확인하세요.", 누락은 필수 입력 문구. 그 밖의 Spring MVC 예외(경로 변수 매핑 누락 같은 서버 설정 오류)는 "처리하지 못한 예외" 행 | Bean Validation + `@RestControllerAdvice`. 바인딩 실패(`@ModelAttribute`의 타입 불일치 포함)의 `fieldErrors[].message`도 위 타입 불일치 문구이고 Spring 변환 문구·입력값을 넣지 않는다. 본문 DTO의 필드 오류는 메서드 파라미터 검증으로 올라와도 field가 본문 필드 이름이다. 필드 사이 검사(기간의 `dateFrom <= dateTo` 등)는 클래스 수준 global error를 만들지 않고 field를 정해 보고한다(field dateTo처럼). Bean Validation 제약은 DTO마다 `message`에 입력 검증 문구를 직접 적는다(기본 메시지는 로케일을 따르므로 쓰지 않는다). 깨진 multipart 본문(`MultipartException`, 크기 초과 제외)도 400 INVALID_INPUT, 빈 배열이다 |
| 없는 `/api/` 경로(URL 역할 규칙 통과 뒤), 허용하지 않는 메서드, 지원하지 않는 Content-Type | MVC | 404 NOT_FOUND, 405 METHOD_NOT_ALLOWED, 415 UNSUPPORTED_MEDIA_TYPE | `@RestControllerAdvice` |
| 파일당 크기 초과 | MVC | 413 PAYLOAD_TOO_LARGE | multipart `max-file-size` + `@RestControllerAdvice` |
| 파일 형식(확장자, 매직 바이트), 개수 | 서비스 | 400 FILE_INVALID | `FileStorage` |
| 데이터 소유자 확인, 상태 규칙 | 서비스 | 403 FORBIDDEN, 404 NOT_FOUND, 409 | 각 Service |
| DB 커넥션을 제한 시간 안에 얻지 못함 | MVC | 503 SERVICE_UNAVAILABLE. ERROR 로그를 남긴다. 필터에서 났으면 ERROR 디스패치가 같은 응답을 만든다 | `GlobalExceptionHandler`, `ErrorPageController`(원인 사슬의 `SQLTransientConnectionException`) |
| 처리하지 못한 예외 | MVC | 500 INTERNAL_ERROR(고정 문구, 내부 정보 없음). ERROR 로그에는 원인 예외까지 종류와 코드 위치를 남기고 메시지는 남기지 않는다. DB 오류의 메시지에는 입력값이 들어갈 수 있다. DB 커넥션을 얻지 못한 예외는 503이고 종류만 한 줄로 남긴다. 클라이언트 연결 끊김(`AsyncRequestNotUsableException`, `ClientAbortException`)은 응답을 쓰지 않고 ERROR 로그도 남기지 않는다 | `@RestControllerAdvice` |
| 필터·컨테이너 단계 오류의 ERROR 디스패치(`/error`) | MVC | `{code, message, fieldErrors}`. 400 INVALID_INPUT, 413 PAYLOAD_TOO_LARGE, 원인이 DB 커넥션 대기 초과면 503 SERVICE_UNAVAILABLE, 그 외 500 INTERNAL_ERROR | Boot `ErrorController`를 대체한 구현. ERROR 디스패치(`dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()`)만 공개다. 요청으로 직접 부른 `/error`(REQUEST 디스패치)는 "접근 규칙"의 거부(denyAll) 행을 따른다 |

## 코드 구조
도메인마다 `controller`, `service`, `mapper`, `domain`, `dto` 패키지를 둔다. 도메인은 `member`, `grade`, `job`, `application`, `settlement`, `review`, `seeker`, `report`, `notification`, `weather`, `admin`이다. `common`은 공통 코드, `batch`는 일 배치다.

| 계층 | 하는 일 |
|---|---|
| Controller | 요청 검증, 인증 사용자 전달, DTO 변환 |
| Service | 업무 규칙, 상태 전이, 트랜잭션 |
| Mapper | SQL |

- Service는 자기 도메인의 Mapper와 다른 도메인의 Service만 부른다. 다른 도메인의 테이블은 읽기 조인만 하고 쓰지 않는다.
- 순환 의존은 도메인 이벤트로 푼다. 예를 들어 회원을 정지하면 `member`가 이벤트를 내고 `application`이 지원을 취소한다. 이벤트는 같은 트랜잭션에서 처리한다.
- 앞 도메인이 뒤 도메인의 정보를 물어야 하면 앞 도메인에 인터페이스를 두고 뒤 도메인이 구현한다.
- 이 규칙은 ArchUnit 테스트가 검사한다.

## 인증
- 서버 세션과 쿠키를 쓴다. 정지, 탈퇴, 비밀번호 변경 때 세션을 바로 끊을 수 있다.
- 변경 요청은 `XSRF-TOKEN` 쿠키의 값을 `X-XSRF-TOKEN` 헤더로 보내야 한다.
- 로그인한 요청마다 회원 상태를 DB에서 확인한다. 정지된 회원의 요청은 다음 요청부터 막힌다.
- 비밀번호는 BCrypt로 해시한다. 연속으로 실패하면 로그인을 잠근다.
- 전화번호와 관리자 인증 앱의 비밀값은 AES-256-GCM으로 암호화해 저장한다. 값에 키 버전을 적어 키를 바꿀 수 있다.
- 로그인 실패는 정규화한 이메일과 IP의 짝마다 backend 메모리에서 센다. 회원 행을 잠그지 않아 없는 이메일이나 다른 IP의 대입이 회원의 로그인을 막지 못한다. backend를 다시 띄우면 센 횟수와 잠금이 사라진다.
- 비밀번호가 바뀌면 `member.credential_version`을 1 올린다. 세션에 담은 값과 다르면 그 세션의 요청은 401이라, 다른 기기에 남은 세션이 끊긴다.
- 비밀번호 해시는 트랜잭션 밖에서 동시에 두 개까지만 계산한다. 계산하는 동안 DB 커넥션과 행 잠금을 쥐지 않는다. 계산하는 사이 비밀번호가 바뀌었으면 409 CONFLICT_RETRY다. 이유는 아래 [커넥션과 트랜잭션](#커넥션과-트랜잭션)에 있다.

### 접근 규칙
URL 규칙은 역할만 본다. 데이터의 소유자는 Service가 확인한다.

| 구분 | 경로 |
|---|---|
| 공개 | `/error`의 ERROR 디스패치만(직접 요청한 `/error`는 거부 행), `GET /api/jobs`, `GET /api/jobs/{id:\d+}`, `GET /api/jobs/{id:\d+}/questions`, `GET /api/files/{id:\d+}`, `GET /api/files/{id:\d+}/thumbnail`, `GET /api/codes/**`, `GET /api/auth/csrf`, `POST /api/auth/signup`, `POST /api/auth/login`, `POST /api/auth/password-reset-request`, `POST /api/auth/logout`(`LogoutFilter`가 URL 규칙보다 먼저 처리한다. 세션이 없어도 204), `GET /actuator/health`(nginx는 프록시하지 않는다) |
| 로그인한 누구나 (USER, ADMIN) | `GET·PATCH /api/members/me`, `PATCH /api/members/me/password` |
| 관리자만 | `/api/admin/**` |
| 일반회원(USER)만 | 위에 없는 나머지 `/api/**` (관리자가 호출하면 403) |
| 관리자만 (`/api/**` 밖) | Swagger UI, `/v3/api-docs` |
| 거부(denyAll) | 위에 없는 `/api/**` 밖의 모든 경로. 미인증 401 UNAUTHORIZED, 인증됨 403 FORBIDDEN이고 응답은 아래 공통 오류 JSON이다 |

## 동시성
### 원칙
- 격리 수준은 READ COMMITTED다. 경쟁하는 상태는 행을 잠근 뒤 읽은 값으로 판단한다.
- 잠금 순서는 공고, 회원, 지원, 근무다. 같은 테이블의 여러 행은 id 오름차순으로 잠근다. 모든 경로가 이 순서를 지켜 교착을 줄인다.
- 교착이나 잠금 대기 초과가 나면 409 CONFLICT_RETRY를 준다. 지원, 지원 수락, 지원 취소, 제안 수락의 교착만 서버가 새 트랜잭션으로 한 번 다시 실행한다(50 ms 뒤). 취소한 공고에 다시 지원하거나 취소한 날짜에 다시 수락될 때(취소가 대기자를 수락하는 자동 승계도 같다) InnoDB의 유니크 중복 검사와 purge가 겹쳐 나는 교착이라 잠금 순서로 막을 수 없다. 취소와 재지원을 간격 없이 되풀이한 18,000건에서 실패가 64건에서 0건이 됐다. 취소와 제안 수락을 되풀이한 18,000건에서는 18건에서, 취소와 지원 수락을 되풀이한 54,000건에서는 187건에서 0건이 됐다. 자동 승계로 이어진 취소 12,000건에서는 22건에서 0건이 됐다. 하루 횟수 제한 없이 잰 값이다. 다른 경로의 교착은 잠금 순서가 어긋났다는 신호라 숨기지 않는다. 잠금 대기 초과를 다시 실행하면 커넥션을 최대 3초 더 쥐므로 하지 않는다.
- 일괄 취소는 대상 지원의 id를 모으고, id 오름차순으로 한 문장에 `FOR UPDATE`로 잠근 뒤, 상태를 다시 확인해 통과한 것만 한 문장으로 바꾼다.
- 한 경로에서 어떤 회원은 `FOR UPDATE`로, 어떤 회원은 `FOR SHARE`로 잠가야 하면 `lockMixed`가 합친 id 오름차순으로 한 행씩 잠근다.
- **지원 취소는 대기자가 많을 수 있어 `lockMixedInRuns`로 잠근다.** 합친 id 오름차순에서 같은 잠금이 이어지는 구간마다 한 문장이다. `FOR SHARE`가 구인자와 취소된 지원의 작업자 둘뿐이라 다섯 문장을 넘지 않는다. 대기자 3,000명에서 취소가 1,653 ms에서 54 ms가 됐다. 기각: `FOR UPDATE`와 `FOR SHARE`를 두 문장으로 나누기. 전체 id 순서가 깨져 교착이 생길 수 있다. 기각: 모두 `FOR UPDATE`로 잠그기. 구인자의 다른 공고에서 하는 지원과 수락까지 기다린다.
- **지원 취소는 대기자 전원이 아니라 빈 날짜를 채울 앞쪽 대기자만 잠근다.** 공고를 잠근 뒤 잠금 없는 조회로 승계를 미리 계산해, 지원 순서에서 빈 날짜가 모두 찰 때까지의 대기자를 고른다. 건너뛸 대기자도 그 범위에 넣어 잠근다. 잠근 뒤 같은 판정을 다시 한다. 빈 날짜가 남았는데 잠그지 않은 대기자가 있으면 트랜잭션을 되돌리고, 대기자 전원을 잠가 한 번 다시 실행한다. 공고를 잠근 동안 그 공고의 대기 지원은 늘지 않고 순서도 바뀌지 않아, 잠근 범위로 빈 날짜가 차면 전원을 잠갔을 때와 결과가 같다. 대기자 3,000명에서 첫 대기자가 승계되는 취소가 잠그는 대기자의 회원이 3,000명에서 1명이 됐다. 그 취소를 되풀이하는 동안 다른 요청이 대기자의 회원 행을 기다린 시간의 p99는 37.40 ~ 38.42 ms에서 2.86 ~ 2.92 ms가 됐다([측정](perf/backfill.md)). 대가: 다시 실행한 취소는 트랜잭션이 두 번이다. 미리 계산의 조회는 대기자 수에 비례한다. 앞쪽을 많이 건너뛰면 그만큼 잠근다. 기각: 건너뛸 대기자를 잠그지 않기. 서로의 공고를 기다리던 두 사람이 함께 취소하면 서로를 건너뛰어 아무도 승계되지 않는다. 기각: 모자라면 쥔 잠금 위에 더 잠그기. 대기 순서와 회원 id 순서가 달라 id 오름차순이 깨진다.
- 같은 날 두 곳에서 일하는 것은 `work_schedule`의 `UNIQUE (worker_id, work_date)`가 마지막으로 막는다.

### 수락
```mermaid
sequenceDiagram
    participant A as 수락 요청 1
    participant DB as MySQL
    participant B as 수락 요청 2
    A->>DB: 공고 행 FOR UPDATE
    B->>DB: 공고 행 FOR UPDATE (기다림)
    A->>DB: 공고 상태와 날짜별 자리 확인
    A->>DB: 회원 FOR SHARE, 지원 FOR UPDATE, 지원 상태 확인
    A->>DB: 근무 INSERT, 지원 ACCEPTED, 수락 인원 증가
    A->>DB: COMMIT
    DB-->>B: 잠금 얻음
    B->>DB: 날짜별 자리 확인
    B-->>B: 자리가 없으면 409 HEADCOUNT_FULL
```

### 경로별 잠금
| 경로 | 잠그는 순서 | 경쟁 결과 |
|---|---|---|
| 가입·관리자 회원 등록·공통코드 등록 | 잠금 없이 INSERT | UNIQUE(email)·PK(group_code, code) 위반(`DuplicateKeyException`)은 Service가 잡아 409 DUPLICATE(field email / code)로 바꾼다. `@RestControllerAdvice`에서 일괄 변환하지 않는다(수락의 유니크 위반은 SCHEDULE_CONFLICT) |
| 수락 vs 수락 (같은 공고) | `job_post` FOR UPDATE → 지원자·구인자 `member` FOR SHARE → 지원 FOR UPDATE → `work_schedule` INSERT | `job_post` 잠금으로 줄을 선다. 같은 날짜의 자리가 1개면 그 날짜를 고른 지원 중 첫 건만 성공하고 나머지는 HEADCOUNT_FULL이다(날짜가 겹치지 않는 지원은 모두 성공한다). 수락의 시각(`accepted_at`, 날짜 규칙의 오늘)은 `job_post` 잠금 직후에 한 번 읽는다 |
| 수락 vs 수락 (다른 공고, 같은 작업자) | 각자 자기 `job_post` → `member` FOR SHARE(공유라 서로 막지 않음) → `work_schedule` INSERT(날짜 오름차순) | `UNIQUE (worker_id, work_date)`에서 뒤 건이 기다렸다가 앞 건이 커밋하면 SCHEDULE_CONFLICT, 롤백하면 성공 |
| 수락 vs 공고 취소 | 둘 다 `job_post` FOR UPDATE부터 | 취소가 먼저면 수락은 공고 상태에서 INVALID_STATE. 수락이 먼저면 취소가 그 ACCEPTED 지원까지 E-16대로 취소 |
| 수락 vs 지원 취소 | 둘 다 `job_post` FOR UPDATE → 구인자·작업자 `member` FOR SHARE(id 오름차순) → 지원 FOR UPDATE | 취소가 먼저면 수락은 지원 상태에서 INVALID_STATE. 수락이 먼저면 취소는 ACCEPTED 취소로 처리(E-16, E-02) |
| 거절 | `job_post` FOR UPDATE → 지원 FOR UPDATE, APPLIED 확인 | 수락·취소와 `job_post` 잠금으로 줄을 선다. 먼저 상태가 바뀌었으면 INVALID_STATE |
| 지원 취소 (작업자·구인자, 지원 상태 무관) | 지원 일반 SELECT(바뀌지 않는 `job_post_id`, `applicant_id`) → `job_post` FOR UPDATE(`lockForUpdate`) → (지원이 ACCEPTED면 일반 SELECT로 승계 대기 지원을 모으고, 그 가운데 잠글 앞쪽 범위를 일반 SELECT로 미리 계산한다) → 구인자·작업자 `member` FOR SHARE와 앞쪽 범위의 승계 대기 지원자 `member` FOR UPDATE(합친 id 오름차순, 같은 잠금이 이어지는 구간마다 한 문장) → 지원 FOR UPDATE(취소할 지원과 앞쪽 범위의 승계 대기 지원을 합친 id 오름차순 한 문장) → (ACCEPTED면) `work_schedule` FOR UPDATE → (승계 후보가 있으면) 고른 날짜에 다른 근무가 있는 후보를 일반 SELECT로 찾아 뺀다 → (승계로 수락한 지원마다) `work_schedule` INSERT | 당사자 확인은 잠근 뒤 `applicant_id`·`poster_id`로 한다. 403·404 구분은 API "당사자 권한 판정"이다. 상태가 먼저 바뀌었으면 INVALID_STATE. 승계는 취소와 같은 `job_post` 잠금 안이라 같은 공고의 수락·제안 수락·다른 취소와 줄을 선다. 승계 대기 지원자의 정지·탈퇴(`member` FOR UPDATE)와는 `member` 잠금에서 줄을 선다(잠근 행의 회원이 ACTIVE가 아니거나 지원이 APPLIED가 아니면 후보에서 뺀다). 승계와 같은 작업자의 다른 공고 수락이 겹치면 `member`에서 줄을 선다. 수락이 먼저면 승계가 커밋된 근무를 읽고 그 후보를 건너뛴다. 승계가 먼저면 수락이 `UNIQUE (worker_id, work_date)`에 걸려 SCHEDULE_CONFLICT다. 승계 대기 지원자를 FOR UPDATE로 잠그므로, 서로의 공고에 대기 중인 두 작업자가 함께 취소하면 `member`에서 줄을 선다. 앞쪽 범위는 지원 순서에서 비었던 날짜가 모두 찰 때까지의 대기 지원이다. 건너뛸 대기 지원(같은 날 다른 근무, 지원자가 ACTIVE가 아님, 가득 찬 다른 날짜)도 범위에 넣어 잠근다. 채울 대기 지원이 없으면 범위는 전부다. 잠근 뒤 같은 판정을 다시 한다. 비었던 날짜가 남고 범위 밖에 대기 지원이 있으면 트랜잭션을 되돌리고 대기 지원자 전원을 잠가 한 번 다시 실행한다. 범위 밖 지원자의 `member`는 잠그지 않는다. 구인자의 ACCEPTED 취소면 지원을 잠근 뒤 일반 SELECT로 그 공고의 최근 수락 취소 수를 센다(REQUIREMENTS 6절 "구인자 수락 취소 한도"). 같은 공고의 다른 취소는 `job_post` 잠금에서 줄을 서고 커밋된 뒤에 읽으므로(READ COMMITTED) 동시에 취소해도 한도를 함께 넘지 않는다 |
| 남은 날 취소 (작업자) | 지원 일반 SELECT(바뀌지 않는 `job_post_id`, `applicant_id`) → `job_post` FOR UPDATE → 구인자·작업자 `member` FOR SHARE(id 오름차순, `lockForShare(ids, 작업자 id)`) → 지원 FOR UPDATE → 지울 `work_schedule` FOR UPDATE(id 오름차순) → 근무와 `job_application_date` DELETE | 지원 취소, 출근 체크, 자동 출근과 `job_post` 잠금으로 줄을 선다. 전체 취소나 자동 출근이 먼저면 INVALID_STATE. 구인자가 지난 근무를 먼저 처리하면 더는 막힌 상태가 아니라 INVALID_STATE이고 작업자는 전체 취소를 쓴다 |
| 지원(apply) vs 정지·차단 | 지원: `job_post` FOR UPDATE → 지원자·구인자 `member` FOR SHARE → `member_block` FOR SHARE → 지원 INSERT. 정지: 대상 `member` FOR UPDATE와 처리 관리자 `member` FOR SHARE(`lockMixed`) → APPLIED 지원 UPDATE. 차단 생성: 두 `member` FOR UPDATE(id 오름차순) → `member_block` INSERT → APPLIED 지원 취소("동시성"의 일괄 취소: id 수집 → id 오름차순 한 문장 FOR UPDATE) | 정지·차단이 먼저면 지원은 회원 상태(404 또는 INVALID_STATE)나 BLOCKED로 실패. 지원이 먼저면 정지·차단의 APPLIED 취소 UPDATE가 새 지원까지 취소 |
| 수락 vs 정지·차단 | 수락: 위 수락 순서. 정지·차단: 위와 같음 | 정지·차단이 먼저면 수락은 지원 상태(이미 CANCELED)나 회원 상태에서 INVALID_STATE. 수락이 먼저면 ACCEPTED는 유지(E-05, E-11) |
| 탈퇴 vs 수락 | 탈퇴: 본인 `member` FOR UPDATE → MEM-05 검사(잠금 뒤 첫 읽기) → 비식별 처리 → APPLIED 지원 취소(E-15, "동시성"의 일괄 취소). 수락: 위 수락 순서 | 탈퇴가 먼저면 수락은 지원자가 ACTIVE가 아니라 INVALID_STATE(E-15). 수락이 먼저면 탈퇴는 ACCEPTED 근무를 보고 WITHDRAW_BLOCKED |
| 출근 체크 vs 자동 출근 vs 이의 판정 vs 지원·공고 취소 | 출근 체크·자동 출근·지원·공고 취소는 `job_post` FOR UPDATE → 구인자·작업자 `member` FOR SHARE(id 오름차순) → 지원 FOR UPDATE → `work_schedule` FOR UPDATE(출근 체크는 대상 날짜 한 행). 이의 판정은 아래 이의 판정 행의 순서다(처리 관리자 `member`와 `attendance_dispute` 포함) | 출근 체크는 근무가 PENDING이고 지원이 ACCEPTED일 때만 바꾸고, 아니면 409 INVALID_STATE다. 자동 출근은 묶음 단위로 이 순서를 지킨다(종류마다 id 오름차순 한 문장). 지원이 ACCEPTED가 아니거나 마지막 작업일 + 3일이 targetDate보다 뒤면 BusinessException이고, 묶음을 롤백한 뒤 한 건씩 다시 처리해 그 건만 건너뛴다("배치"). 지원이 ACCEPTED면 PENDING 근무만 ATTENDED(SYSTEM)로 바꾸고 PENDING이 아닌 근무는 그대로 둔다. DISPUTED 근무나 이의 가능 근무가 있으면 지원은 끝내지 않는다. 이의 판정과 자동 출근은 `job_post` 잠금으로 줄을 선다. 판정이 먼저면 배치는 DISPUTED가 없어진 지원을 처리하고, 배치가 먼저면 PENDING만 ATTENDED(SYSTEM)로 바꾸고 지원은 판정이 나중에 끝낸다. 지원·공고 취소는 잠근 뒤 근무를 읽어 E-16과 E-21의 취소 제한을 판정한다. 출근 신고가 먼저면 구인자의 취소는 ATTENDANCE_UNCHECKED, 취소가 먼저면 출근 신고는 INVALID_STATE다. 지난 근무의 출근 체크와 작업자의 취소는, 취소가 먼저면 ATTENDANCE_AWAITING_POSTER이고 체크가 먼저면 취소할 수 있다 |
| 출근 신고 | 근무와 지원을 조인한 일반 SELECT(바뀌지 않는 `job_post_id`, `applicant_id`) → `job_post` FOR UPDATE(`lockForUpdate`) → 지원 FOR UPDATE → `work_schedule` FOR UPDATE(대상 한 행) | `member`는 잠그지 않는다(INSERT가 없다). 근무 변경을 모두 `job_post` 잠금 뒤에 두는 원칙(settlement `createFor`)을 지킨다. 출근 체크가 먼저 NO_SHOW로 바꿨으면 출근 신고는 PENDING이 아니라 INVALID_STATE. 출근 신고가 먼저 CODE를 남겼으면 노쇼 처리는 INVALID_STATE |
| 노쇼 이의 | 근무와 지원을 조인한 일반 SELECT → `job_post` FOR UPDATE(`lockForUpdate`) → 구인자·작업자 `member` FOR SHARE(id 오름차순, `lockForShare(ids)`, 상태를 보지 않는다) → 지원 FOR UPDATE → `work_schedule` FOR UPDATE → `attendance_dispute` INSERT | `UNIQUE (schedule_id)`가 근무 하나에 이의 한 번을 지킨다. 근무가 이미 DISPUTED면 그 전에 INVALID_STATE. 자동 출근이 먼저 지원을 끝냈으면 지원 상태에서 INVALID_STATE |
| 이의 판정 | `attendance_dispute`와 지원을 조인한 일반 SELECT(바뀌지 않는 `schedule_id`, `application_id`, `job_post_id`, `poster_id`, `worker_id`) → `job_post` FOR UPDATE(`lockForUpdate`) → 구인자·작업자·처리 관리자 `member` FOR SHARE(합친 id 오름차순, `lockForShare(ids)`. `admin_id` FK 검사가 거는 S 잠금을 미리 잡는다) → 지원 FOR UPDATE → `work_schedule` FOR UPDATE → `attendance_dispute` FOR UPDATE, RECEIVED 확인 → (종료 조건) `SettlementService#createFor` | 두 관리자가 같은 이의를 동시에 판정하면 뒤 건은 RECEIVED가 아니라 INVALID_STATE |
| 신고 처리 | `report` FOR UPDATE → RECEIVED 확인 → 신고자·피신고자 `member` FOR UPDATE와 처리 관리자 `member` FOR SHARE(`lockMixed`로 세 행을 합친 id 오름차순으로 한 행씩) → 상태 확인 → (승인) `member_block` INSERT → APPLIED 지원 취소("동시성"의 일괄 취소) | RECEIVED가 아니면 INVALID_STATE. 둘 중 하나라도 WITHDRAWN이면 차단 없이 승인(E-12). INSERT가 활성 차단 유니크(`UNIQUE (member_low_id, active_key)`)에 걸리면 같은 트랜잭션에서 기존 활성 차단을 `FOR SHARE`로 다시 읽어 `block_id`로 연결하고 이벤트는 내지 않는다. 유니크 위반 예외는 Service 안에서 잡고 `@Transactional` 경계 밖으로 던지지 않는다 |
| 차단 해제 | `member_block` 일반 SELECT(바뀌지 않는 `member_low_id`, `member_high_id`) → 두 회원 `member` FOR UPDATE와 처리 관리자 `member` FOR SHARE(`lockMixed`로 합친 id 오름차순으로 한 행씩) → `member_block` FOR UPDATE → 활성 확인 | 이미 해제됐으면 INVALID_STATE |
| 신고 접수 | 잠그기 전 일반 SELECT로 대상 `member` 존재와 본인·ADMIN 여부 확인(API "신고 접수 판정 순서" 2·3) → (`applicationId`를 지정했으면) `peekParties`: 지원과 공고를 조인한 일반 SELECT(바뀌지 않는 `job_post_id`, `applicant_id`, `poster_id`), (`jobPostId`를 지정했으면) `job_post` 일반 SELECT로 존재와 바뀌지 않는 `poster_id` 확인(`applicationId`가 없고 `poster_id`가 `targetId`이면 글 신고다. 이 값으로 아래 공고 잠금의 종류를 정한다), (`seekerPostId`를 지정했으면) `seeker_post` 일반 SELECT로 존재와 바뀌지 않는 `member_id`(작성자) 확인(같은 순서 4·5. 대상 회원과 공고의 두 일반 SELECT는 report Mapper XML의 읽기 조인으로 행 존재와 바뀌지 않는 `member_type`·`poster_id`만 본다. `requireViewable`·`getProfile`은 쓰지 않는다. 오류 우선순위는 API "신고 접수 판정 순서" 4) → (공고가 정해졌으면) `job_post` FOR SHARE(`lockForShare`. 글 신고면 처음부터 FOR UPDATE인 `lockForUpdate`로 잠근다(E-33). FOR SHARE로 잠근 뒤 FOR UPDATE로 올리지 않는다(동시 신고끼리 교착한다). 그사이 공고가 삭제돼 404면 400 INVALID_INPUT(field jobPostId)로 바꾼다) → 신고자·대상 `member` FOR SHARE(id 오름차순) → (지정했으면) 지원 FOR SHARE(`getParties`) → (`seekerPostId`를 지정했으면) `seeker_post` FOR UPDATE(`lockForUpdate`, 임시 가림 판정을 직렬화한다) → 활성 `member_block` FOR SHARE(조회 가능 여부 판정, 제안 보내기와 같은 순서) → `report` INSERT → (글 신고면) REQUIREMENTS 6절 "글 신고 임시 가림 기준"의 조건을 채운 RECEIVED 글 신고 수를 세고(신고자 `member`와 완료 지원·공고는 일반 SELECT) 기준 이상이면 `blind`(이미 잡은 글 행의 UPDATE와 알림 INSERT뿐이라 새 잠금이 없다. 격리 수준이 READ COMMITTED라 먼저 커밋한 신고가 수에 들어간다). `seeker_post`는 `member` 뒤에 잠그므로 관리자 구직 글 내리기(관리자 `member` → `seeker_post`)와 순서가 어긋나지 않는다 | 대상 상태는 잠근 뒤 읽은 값으로 판단한다. 신고자가 잠근 뒤 ACTIVE가 아니면 409 INVALID_STATE(API "신고 접수 판정 순서"). 같은 신고자의 처리 전 중복은 `report`의 유니크 제약에서 DUPLICATE |
| 임시 가림 다시 보이기 (관리자, 일 배치 RESTORE_BLINDED) | 글 행(`job_post` 또는 `seeker_post`) FOR UPDATE 하나만 잠근다. 일 배치는 대상 id를 일반 SELECT로 읽어 공고를 id 오름차순으로 모두 처리한 뒤 구직 글을 id 오름차순으로 처리한다. 알림 INSERT는 FK가 없어 부모 행을 잠그지 않는다 | 잠근 뒤 `blinded_at`과 `status`를 다시 확인한다. 조건이 아니면 관리자 요청은 409 INVALID_STATE, 일 배치는 건너뛴다 |
| 평가 작성 | `peekParties`: 지원과 공고를 조인한 일반 SELECT(바뀌지 않는 `job_post_id`, `applicant_id`, `poster_id`) → 구인자·작업자 `member` FOR SHARE(id 오름차순) → 지원 FOR SHARE(`getParties`) → `review` INSERT | 중복은 `review`의 유니크 제약에서 DUPLICATE |
| 등급 재산정 vs 등급 지정 | 재산정은 잠금 없이 실적을 센 뒤 등급이 바뀌는 회원만, 지정은 대상만 `member` FOR UPDATE → 상태와 `grade_locked_until` 다시 확인 | 지정이 먼저면 재산정은 잠금 뒤 `grade_locked_until`을 보고 예외 없이 건너뛴다(skip 아님, "배치" Step). 재산정이 먼저면 지정이 그 결과 위에 덮어쓴다 |
| 정보 수정·공고 등록 vs 탈퇴 | 정보 수정: 본인 `member` FOR UPDATE. 공고 등록: 구인자 `member` FOR SHARE → `job_post` INSERT. 탈퇴: 본인 `member` FOR UPDATE | 탈퇴가 먼저면 정보 수정·공고 등록은 잠근 뒤 읽은 회원 상태가 ACTIVE가 아니라 409 INVALID_STATE다. 공고 등록이 먼저면 탈퇴는 진행 중 공고를 보고 WITHDRAW_BLOCKED |
| 공고 수정·삭제·사진 추가·삭제, 마감·완료 배치 | `job_post` FOR UPDATE → 진행 중·전체 지원 유무 확인. 사진 추가·삭제는 지원 유무를 보지 않는다. 사진 추가는 잠그기 전에 권한, 상태, 장수를 일반 SELECT로 먼저 확인한다 | 수락·지원과 `job_post` 잠금으로 줄을 선다. 진행 중 지원 유무 판단(E-04, E-13)이 수락과 어긋나지 않는다. |
| 관리자 공고 내리기 | `job_post` FOR UPDATE → 처리 관리자 `member` FOR SHARE(`hidden_by` FK 검사의 S 잠금을 미리 잡는다) → 상태·날짜 확인 → 구인자·ACCEPTED 작업자 `member` FOR SHARE(id 오름차순) → 지원 FOR UPDATE → `work_schedule` FOR UPDATE(공고 취소와 같은 순서, 리스너가 이어서 `job_offer`) | 공고 수정·취소·수락·이의 판정과 `job_post` 잠금으로 줄을 선다. 먼저 상태가 바뀌었으면 INVALID_STATE. 내리기가 먼저면 구인자의 수정·삭제·취소는 OPEN·CLOSED가 아니라 INVALID_STATE. 이의 판정이 `job_post`를 쥔 동안 내리기는 아무 행도 쥐지 않고 기다리므로, 그 관리자 행을 FOR UPDATE로 잠그는 요청이 끼어도 판정이 관리자 행을 얻는다. 이의가 걸렸거나 오늘 코드 없이 출근을 신고한 PENDING 근무가 있는 ACCEPTED 지원은 잠근 뒤 근무를 읽어 건너뛴다 |
| 지급 완료 | `settlement` FOR UPDATE → 소유자(`poster_id`) 확인 → UNPAID 확인 | 이미 PAID면 INVALID_STATE |
| 문의 등록 | `job_post` FOR SHARE(`lockForShare`) → 조회 가능 여부 확인 → 질문자·구인자 `member` FOR SHARE(id 오름차순, `lockForShare(ids, 질문자 id)`) → `member_block` FOR SHARE → 문의 수와 오늘 문의 수 일반 SELECT → `job_question` INSERT | 정지·탈퇴가 먼저면 잠근 뒤 질문자가 ACTIVE가 아니라 INVALID_STATE. 차단이 먼저면 BLOCKED. 공고 삭제가 먼저면 NOT_FOUND. 같은 회원의 동시 등록은 서로 막지 않아 문의 수 한도를 넘길 수 있다(API "문의 등록 판정 순서" 6) |
| 문의 삭제 vs 답변 | 삭제: `job_question` 일반 SELECT로 소유자 확인 → 답변이 없다는 조건의 DELETE. 답변: 공고 일반 SELECT로 당사자 판정 → `answer IS NULL` 조건의 `job_question` UPDATE → 0행이면 조건 없는 UPDATE(API "문의 답변 판정 순서" 3) | 답변이 먼저면 삭제는 지운 행이 0이라 INVALID_STATE. 삭제가 먼저면 답변은 두 UPDATE 모두 바꾼 행이 0이라 NOT_FOUND. 같은 문의의 첫 답변 둘이 겹치면 조건 UPDATE는 하나만 1행을 바꿔 알림은 한 건이다 |
| 구직 글 등록 vs 등록·탈퇴 | 작성자 `member` FOR SHARE → 오늘 등록한 구직 글 수 일반 SELECT → 내 OPEN 구직 글 FOR UPDATE → (지났으면 CLOSED) → `seeker_post` INSERT. 탈퇴: 본인 `member` FOR UPDATE → … → OPEN 구직 글 FOR UPDATE → CLOSED → OFFERED 제안 일괄 취소(`job_offer` id 오름차순 FOR UPDATE). seeker 리스너도 `seeker_post` → `job_offer` 순서로 잠근다 | 같은 회원의 동시 등록은 OPEN 글이 없으면 서로 막지 않고 INSERT의 UNIQUE(open_key)에서 뒤 건이 앞 건 커밋을 기다렸다가 `DuplicateKeyException` → 409 DUPLICATE. 탈퇴가 먼저면 등록은 잠근 뒤 회원이 ACTIVE가 아니라 INVALID_STATE |
| 구직 글 수정·마감 vs 관리자 내리기 | 수정·마감: `seeker_post` FOR UPDATE. 내리기: 처리 관리자 `member` FOR SHARE → `seeker_post` FOR UPDATE | 줄을 선다. 내리기가 먼저면 수정·마감은 OPEN이 아니라 INVALID_STATE |
| 제안 보내기 | 구직 글 일반 SELECT(조회 가능 여부) → `job_post` FOR UPDATE(`lockOwnedForUpdate`) → 구인자·구직자 `member` FOR SHARE(id 오름차순) → `seeker_post` FOR SHARE → `member_block` FOR SHARE → 지원·제안 일반 SELECT → `job_offer` INSERT | 같은 공고의 제안·수락과 `job_post` 잠금으로 줄을 선다. 정지·차단이 먼저면 회원 상태(INVALID_STATE)나 BLOCKED, 구직 글 수정·마감이 먼저면 커밋된 값으로 판정한다(FOR SHARE가 기다린다) |
| 다시 부르기 제안 보내기 | 담은 사이 일반 SELECT(`favorite_worker`) → `job_post` FOR UPDATE(`lockOwnedForUpdate`) → 구인자·작업자 `member` FOR SHARE(id 오름차순, 작업자 ACTIVE 확인) → `member_block` FOR SHARE → 지원·제안 일반 SELECT → `job_offer` INSERT | "제안 보내기"에서 구직 글 읽기·`seeker_post` FOR SHARE만 빠지고 나머지 순서·판정은 같다(E-43). 담은 사이는 구인자 자신의 행이라 일반 SELECT로 읽고, 그 뒤 빼기는 제안을 막지 않는다(제안 쓰기 시점의 행으로 충분하다) |
| 다시 부르기 담기·빼기 | 담기: 구인자·작업자 `member` FOR SHARE(id 오름차순) → 지원 COMPLETED 일반 SELECT → `member_block` FOR SHARE(`MemberBlockPolicy`, 지원·제안과 같은 읽기) → `favorite_worker` INSERT. 빼기: id 일반 SELECT → id로 DELETE. 탈퇴 파기도 id를 모아 오름차순으로 한 행씩 DELETE | 담기는 정지·탈퇴·차단과 `member` 잠금으로 줄을 선다. 중복은 UNIQUE `(poster_id, worker_id)`가 막고 DuplicateKey를 409 DUPLICATE로 바꾼다. 빼기와 파기가 같은 행을 지울 때 모두 PK부터 잠가 교착하지 않는다(`(poster_id, worker_id)`나 `worker_id` 조건으로 지우면 서로 다른 보조 인덱스부터 잠근다) |
| 제안 수락 vs 수락·철회·거절·공고 취소 | 제안 일반 SELECT(바뀌지 않는 `job_post_id`, `poster_id`, `worker_id`) → `job_post` FOR UPDATE(`lockForUpdate`) → 구인자·구직자 `member` FOR SHARE(id 오름차순) → 제안 일반 SELECT(OFFERED) → `job_application` INSERT → `job_application_date` INSERT → `work_schedule` INSERT(날짜 오름차순) → `job_offer` OFFERED 조건 UPDATE. 철회·거절: 제안 일반 SELECT → `job_post` FOR UPDATE → `job_offer` FOR UPDATE | 모두 `job_post` 잠금으로 줄을 선다. 같은 날짜의 자리가 1개일 때 그 날짜를 제안한 두 제안을 동시에 수락하면 뒤 건은 HEADCOUNT_FULL. 같은 구직자의 다른 공고 수락과는 지원 수락처럼 `UNIQUE (worker_id, work_date)`에서 SCHEDULE_CONFLICT |
| 제안 수락 vs 정지·탈퇴·차단 | 수락: 위 순서. 정지·탈퇴·차단: 대상 `member` FOR UPDATE → APPLIED 지원 취소 → OFFERED 제안 일괄 취소("동시성"의 일괄 취소 규칙) | `member` 잠금으로 줄을 선다. 정지·차단이 먼저면 수락은 제안 상태(CANCELED)에서 INVALID_STATE. 수락이 먼저면 만든 ACCEPTED 지원은 유지된다(E-05, E-11) |
| 모집 마감 배치의 제안 취소 | 대상 공고 id를 `job_post` 일반 SELECT로 구함 → OFFERED 제안 id 수집 → id 오름차순 한 문장으로 `job_offer` FOR UPDATE → OFFERED 재확인 → 한 문장으로 CANCELED(SYSTEM) | 대상 공고는 오늘 >= 첫 작업일이라 같은 제안의 수락은 날짜 판정에서 실패한다. 철회·거절과는 제안 행 잠금으로 줄을 선다 |
| 재설정 요청 무시 | 대상 `member` FOR UPDATE와 처리 관리자 `member` FOR SHARE(`lockMixed`) → `password_reset_requested_at` NOT NULL 확인 → NULL UPDATE, `member_history` INSERT | 같은 요청을 두 관리자가 동시에 처리하면 뒤 건은 앞 건이 커밋한 NULL을 읽고 INVALID_STATE다. 임시 비밀번호 발급과 탈퇴 처리와도 `member` 잠금으로 줄을 선다 |
| 재설정 요청 접수 | 이메일로 찾은 회원 한 행만 FOR UPDATE로 잠그고 id로 UPDATE한다. 다른 행·테이블을 잠그지 않아 잠금 순서 문제가 없다 | 같은 회원의 동시 요청은 행 잠금으로 줄을 서고 뒤 시각이 남는다. 관리자 처리와 겹치면 먼저 커밋한 쪽 값 위에 뒤 건이 쓴다(발급 뒤 요청이면 다시 요청이 남는다) |
| 임시 비밀번호 발급 | 트랜잭션 밖에서 새 해시를 만든다 → 트랜잭션을 열어 대상 `member` FOR UPDATE와 처리 관리자 `member` FOR SHARE(`lockMixed`) → USER·WITHDRAWN 아님 확인 → 비밀번호·`credential_version`·`password_reset_requested_at`·`password_change_required`·`temporary_password_expires_at` UPDATE → 커밋 뒤 메모리의 실패 횟수를 지운다 | 탈퇴 처리가 먼저면 INVALID_STATE. 본인의 비밀번호 변경과는 `member` 잠금으로 줄을 선다. 어느 쪽이 먼저 커밋해도 임시 비밀번호가 남는다. 발급이 먼저면 본인 변경은 409 CONFLICT_RETRY다 |
| 관리자 인증 앱 등록 시작·확인 | 본인 `member` FOR UPDATE(`lockRowForUpdate`) → 인증 앱 열 일반 SELECT(`findOtp`) → 잠근 행이 ACTIVE가 아니거나 이미 등록했으면 INVALID_STATE → 시작: 새 대기 비밀값으로 덮어쓴다 / 확인: 대기 비밀값으로 인증번호 확인 → 대기 값을 등록 값으로 옮기고(옛 키면 지금 키로 다시 써서) 받은 간격 UPDATE | 같은 관리자가 두 탭에서 동시에 시작하면 잠금으로 줄을 서고 뒤 건의 비밀값만 남는다. 앞 탭의 확인은 400 INVALID_INPUT(field code)이다. 확인이 먼저 커밋되면 뒤의 시작·확인은 INVALID_STATE다 |
| 공통코드 수정 | `common_code` FOR UPDATE(대상 한 행) → 없는 코드·REPORT_REASON 확인 → 요청에 있는 필드만 합쳐 UPDATE | 같은 코드의 동시 수정은 잠금으로 줄을 선다. 뒤 건은 앞 건이 커밋한 값을 읽고 자기 요청의 필드만 바꾼다. 다른 필드를 고친 앞 건의 변경이 사라지지 않는다 |
| 푸시 구독 저장 | 잠금 읽기 없이 `push_subscription` 업서트 → 구독 수 일반 SELECT → 5개를 넘은 만큼 DELETE(방금 저장한 endpoint 제외, `created_at`, `id` 오름차순) | 같은 endpoint의 동시 저장은 UNIQUE(endpoint)에서 줄을 서고 뒤 건의 키와 소유가 남는다. 같은 회원의 동시 저장은 잠시 5개를 넘을 수 있다 |
| 탈퇴 파기 (`PURGE_WITHDRAWN`, 회원마다 한 트랜잭션) | 공고 id 일반 SELECT → 그 구인자의 `job_post`를 id 오름차순 FOR UPDATE → 대상 `member` FOR UPDATE(대상 조건 재확인) → `job_offer`, `job_question`, `seeker_post`를 id로 한 행씩 UPDATE, 나머지 UPDATE·DELETE | 관리자의 공고 내리기와는 `job_post` 잠금으로 줄을 선다. 두 실행이 겹치면 뒤 건은 `purged_at`이 채워져 대상이 아니다 |
| 알림 보관 정리 (`PURGE_NOTIFICATIONS`, 1,000행마다 한 트랜잭션) | 지울 발송 기록 id 일반 SELECT(`created_at`, `id` 순서) → 그 id를 `VALUES` 표로 만들어 PK로 조인한 DELETE(`STRAIGHT_JOIN`으로 `VALUES` 표를 먼저 읽는다)(SENT·SKIPPED·FAILED이거나 90일이 지난 행만) → 몫이 남으면 지울 알림 id 일반 SELECT → 같은 방식의 DELETE. `WHERE id IN`은 작은 테이블에서 힌트가 있어도 전체 스캔을 골라 무관한 행의 잠금을 기다려 쓰지 않는다 | 지우는 행은 보관 기간이 지난 행이라 서비스 쓰기와 겹치는 것은 관리자의 다시 보내기와 90일이 지난 PENDING을 처리하는 발송기뿐이다. 겹치면 한 묶음이 커밋할 때까지만 기다린다. 발송기는 한 행씩 자동 커밋이라 교착하지 않고, 지워진 행은 시도를 기록하지 못해 보내지 않는다. 다시 보내기가 먼저 커밋하면 PENDING이라 90일이 지나지 않았으면 지우지 않는다. 목록·안 읽은 수·발송기의 대상 조회는 잠그지 않는 읽기다. READ COMMITTED라 간격 잠금이 없어 새 알림 INSERT를 막지 않는다. 회원 쪽 읽음 처리·모두 읽음은 만든 날짜 >= 오늘 - 90일인 행만 바꾸고 일 배치는 만든 날짜 <= 오늘 - 91일인 행만 지워, 같은 날 안에서는 두 쪽이 잠그는 행이 겹치지 않는다(전에는 모두 읽음이 `(member_id, read_at)` 순서로 잠가 교착했다) |
| 로그인 | 메모리 계수기로 잠금 확인 → 회원 일반 SELECT(잠금 없음)로 판정 → 트랜잭션 밖에서 비밀번호 확인 → 회원이 있고 WITHDRAWN이 아니면 트랜잭션을 열어 대상 `member` FOR UPDATE로 다시 읽어 판정 → 트랜잭션 밖에서 실패 횟수 기록("인증") | 잠그는 행은 `member` 하나다. 인증 앱을 등록한 관리자면 같은 잠금 안에서 인증번호를 확인하고 맞으면 `otp_last_step`을, 비밀값이 평문이거나 옛 키면 `otp_secret`도 UPDATE한다. 같은 인증번호로 동시에 로그인하면 잠금으로 줄을 서고 뒤 건은 앞 건이 쓴 간격을 읽어 OTP_INVALID다. 비밀번호 변경·임시 비밀번호 발급과 FOR UPDATE에서 줄을 선다. 실패 횟수는 계수기가 `synchronized`로 차례로 센다. 확인하는 사이 비밀번호가 바뀌었으면 409 CONFLICT_RETRY |
| 본인 비밀번호 변경·탈퇴 | 본인 `member` 일반 SELECT → 트랜잭션 밖에서 비밀번호 확인(변경은 새 해시도 만든다) → 트랜잭션을 열어 본인 `member` FOR UPDATE → ACTIVE와 비밀번호가 그대로인지 확인 → 쓰기 | 정지·탈퇴 처리가 먼저면 INVALID_STATE. 확인하는 사이 비밀번호가 바뀌었으면(본인 변경, 임시 비밀번호 발급) 409 CONFLICT_RETRY. 비밀번호가 틀렸을 때도 다시 읽어 바뀌었으면 409이고 실패로 세지 않는다 |

## 일 배치
Spring Batch Job 하나가 처리할 날짜(`targetDate`)를 받아 아래 순서로 돈다. 매일 00:10에 어제 날짜로 시작한다. 끝나지 않았으면 00:40, 01:40, 02:40에 다시 시도한다. 관리자가 지난 날짜로 직접 실행할 수도 있다.

대상을 상태로 고르므로 같은 날짜로 다시 돌려도 결과가 중복되지 않는다. 등급은 같은 날짜로 다시 돌리면 대상 전체를 다시 계산하고 결과가 같다. 묶음 크기와 잠금 방식을 고른 이유는 아래 [배치와 잠금](#배치와-잠금)에 있다.

### 실행
- 일일 Job 하나가 `targetDate`를 파라미터로 받는다. 배치의 "지남"은 REQUIREMENTS 6절 날짜 규칙이다.
- 스케줄 실행과 기동: `farmlink.batch.cron`과 `farmlink.batch.retry-cron` 두 `@Scheduled`, 그리고 `ApplicationReadyEvent`가 모두 `DailyBatchScheduler#runMissing`을 부른다. 기동 때는 cron이 `-`가 아닐 때만 부르고, 실패해도 ERROR 로그만 남기고 기동은 계속한다. cron 값은 "설정값"이다.
- 빠진 날짜 채우기(`DailyBatchLauncher#runMissing(어제)`): 실행 중 확인을 한 번 한 뒤, 같은 `synchronized` 블록에서 어제부터 7일 앞까지 날짜마다 마지막 실행을 본다. 처음 실행한 기준일보다 앞 날짜는 보지 않고, 이력이 없으면 어제만 본다. 실행이 없거나 COMPLETED가 아닌 날짜를 앞 날짜부터 시작한다. 일 배치 실행기는 스레드가 하나라 시작한 순서대로 하나씩 돈다. 앞 날짜부터 돌아야 자동 출근 예고가 그 대상의 자동 출근보다 먼저 나간다. 실행 중이면 WARN 로그만 남긴다.
- 등급 산정은 지난 등급 산정 가운데 기준일이 가장 늦은 것보다 앞선 기준일이면 건너뛴다. 옛 기준일로 다시 산정하면 그 뒤 실적으로 오른 회원이 내려갔다가 다음 날 다시 오르고 알림이 두 번 간다.
- 수동 실행: 관리자 API가 같은 `run`을 부른다. `targetDate < 오늘`만 받는다(REQUIREMENTS 6절).
- `run`은 `TaskExecutor`로 Job을 비동기로 시작하고, 끝나기를 기다리지 않고 STARTED 상태의 `BatchExecutionItem`을 바로 돌려준다. 응답 상태 코드는 API `POST /api/admin/batch/daily`다. 결과는 실행 목록 API로 확인한다.
- 실행 중인 일일 Job 실행이 하나라도 있으면(날짜 무관) `run`은 409 INVALID_STATE다. `synchronized` 블록은 실행 중 확인과 시작 요청까지만 감싸고 Job이 끝나기를 기다리지 않는다. 애플리케이션 인스턴스가 하나라는 전제다. 두 개면 FAILED 실행의 재시작이 겹친다. 스케줄 실행이 이 이유로 거절되면 WARN 로그만 남긴다.
- 기동 시 STARTED·STARTING·STOPPING인 일일 Job 실행과 그 Step 실행을 FAILED로 바꾸고 종료 시각을 넣는다. 인스턴스가 하나라 기동 시점에 실제로 도는 실행은 없다. 두 개면 다른 서버가 돌리는 배치를 FAILED로 바꾼다. UNKNOWN인 Step이 있는 실행은 FAILED 대신 UNKNOWN으로 바꾼다. Spring Batch가 UNKNOWN Step의 재시작을 거부하므로 새 JobInstance로 돌게 한다. 정리한 실행마다 기준일과 COMPLETED가 아닌 Step 이름을 ERROR 로그로 남긴다. 아래 재시작 규칙은 이 정리 뒤에 적용한다.
- Job 파라미터: `targetDate`(식별), `rerun`(식별, 정수). 같은 `targetDate`의 마지막 실행을 찾는다.
  - 실행이 없으면 `rerun = 0`으로 시작한다.
  - 마지막 실행이 FAILED 또는 STOPPED면 같은 파라미터로 재시작한다. Spring Batch가 끝난 Step은 건너뛰고 실패한 Step부터 다시 돈다.
  - 마지막 실행이 COMPLETED면 `rerun`을 1 늘려 새 JobInstance로 처음부터 다시 돈다.
  - 마지막 실행이 ABANDONED·UNKNOWN이면 `rerun`을 1 늘려 새 JobInstance로 처음부터 돈다(Spring Batch는 두 상태의 재시작을 거부한다). 대상 조회가 상태 기반이라 결과는 중복되지 않는다(아래 Step 절).
- JobRepository는 MySQL의 `BATCH_*` 테이블을 JDBC로 쓴다.

### Step
1~6번은 사슬 하나, 11~12번은 사슬 하나이고 나머지는 Step마다 사슬 하나다. Step이 실패하면 같은 사슬의 뒤 Step만 돌지 않고 다음 사슬은 돈다. Step이 UNKNOWN이면 Job을 바로 멈춘다.

| 순서 | Step | 방식 | 내용 |
|---|---|---|---|
| 1 | `CLOSE_RECRUITING` 모집 마감 | Tasklet(공고 묶음마다 커밋) | 첫 작업일이 지난 OPEN 공고와, APPLIED 지원이나 OFFERED 제안이 남은 CLOSED 공고를 Step 시작 때 한 번 읽는다. 공고마다 처리할 행 수(공고 1 + APPLIED 지원 + OFFERED 제안)를 함께 세고, id 오름차순으로 담아 합이 `CLOSE_RECRUITING_CHUNK_ROWS`를 넘기 전에 묶음을 끊는다. 공고 하나는 나누지 않아 혼자 상한을 넘는 공고는 단독 묶음이다. 묶음 하나가 트랜잭션 하나다. 그 안에서 `JobService#closeExpired`, `ApplicationService#cancelAppliedOfStartedJobs`(E-14), `JobOfferService#cancelOfferedOfStartedJobs`(E-26)를 차례로 부른다. `cancelAppliedOfStartedJobs`는 취소한 지원마다 작업자에게 APPLICATION_RECRUITING_CLOSED 알림을 같은 트랜잭션에서 `notifyEach`로 만든다. 그래서 커밋된 묶음의 공고에는 APPLIED 지원이나 OFFERED 제안이 남지 않는다. 하나가 실패하면 그 묶음의 취소와 알림이 함께 롤백되고 Step이 FAILED다. 앞 묶음은 커밋된 채 남고, 같은 사슬의 2번은 돌지 않는다. 다시 실행하면 남은 건만 처리한다 |
| 2 | `EXPIRE_APPLICATIONS` 지원 응답 기한 취소 (E-31) | 청크 | reader는 `ApplicationService#findExpireTargets(targetDate)`가 돌려준 대상을 읽고 writer가 청크마다 `expireUnanswered(targets)`를 부른다. 1번이 첫 작업일이 지난 공고의 APPLIED 지원을 먼저 취소하므로 남은 지원만 본다. 1번이 취소한 지원은 마감 알림을 받고 만료 알림은 받지 않는다. 청크 크기는 50이고 청크 하나가 트랜잭션 하나다. 잠금을 짧게 쥐어 지원 요청이 공고 잠금을 기다리는 시간을 줄인다. 청크 안에서 공고를 id 순으로 잠근 뒤 지원을 id 순으로 잠그고 다시 확인한다. 다른 트랜잭션이 잠근 공고와 지원은 기다리지 않고 그 지원을 묶음에서 뺀다(`SKIP LOCKED`). 뺀 지원은 6번이 다시 처리한다. 취소와 알림은 같은 트랜잭션이다. 예외가 나면 그 청크만 롤백되고 Step이 FAILED다. 앞 청크는 커밋된 채 남고 다시 실행하면 남은 건만 처리한다. reader는 `saveState=false`라 재시작하면 대상 조회를 처음부터 한다 |
| 3 | `AUTO_ATTENDANCE` 자동 출근 (E-01) | 청크 | `ApplicationService#findAutoAttendTargets(targetDate)`가 돌려준 지원 id를 읽어 writer가 청크마다 `autoAttend(ids, targetDate)`를 한 번 부른다. 청크 크기는 50건(`AUTO_ATTENDANCE_CHUNK_SIZE`)이고 청크 하나가 트랜잭션 하나다. 묶음의 공고를 모두 잠근 뒤 회원, 지원, 근무로 넘어간다. 한 건씩 돌며 다음 건의 `job_post`를 잠그면 `member` 뒤에 `job_post`를 잠그게 되어 잠금 순서("동시성")를 어긴다. reader는 `saveState=false`라 재시작하면 대상 조회를 처음부터 한다. skip 대상 예외가 나면 Spring Batch가 청크를 롤백하고 지원마다 새 트랜잭션으로 한 건씩 다시 처리한다. 다시 처리해도 예외가 난 지원만 건너뛴다. skip 대상이 아닌 예외가 나면 그 청크만 롤백되고 Step이 FAILED다. 앞 청크는 커밋된 채 남는다 |
| 4 | `ATTENDANCE_NOTICE` 자동 출근 예정 알림 (E-19) | Tasklet | `ApplicationService#noticeAutoAttendance(targetDate)`. 마지막 작업일 + 2일 = targetDate인 지원만 보므로 같은 실행의 AUTO_ATTENDANCE 대상(마지막 작업일 + 3일 <= targetDate)과 겹치지 않는다. targetDate가 어제보다 앞이면 만들지 않고 0이다 |
| 5 | `COMPLETE_POSTS` 공고 완료 (E-03) | Tasklet(공고 묶음마다 커밋) | 마지막 작업일이 지났고 ACCEPTED 지원이 없는 CLOSED 공고 id를 Step 시작 때 한 번 읽고 id 오름차순으로 묶음(`COMPLETE_POSTS_CHUNK_SIZE`)마다 `JobService#completeFinished`를 부른다. 묶음 하나가 트랜잭션 하나다. ACCEPTED 지원이 남은 공고는 잠그지 않는다. 잠근 뒤 상태, 날짜, ACCEPTED 0건을 다시 확인한다. `completed_at`에 처리 시각을 남긴다. 실패와 재실행은 1번과 같다 |
| 6 | `RETRY_EXPIRE_APPLICATIONS` 건너뛴 지원 재처리 (E-31) | Tasklet(공고마다 커밋) | 2번이 잠겨 있어 건너뛴 지원을 다시 처리한다. 대상을 다시 조회해 공고 하나씩 새 트랜잭션으로 `ApplicationService#expireUnansweredOfJob`을 부른다. 그 공고의 잠금을 최대 3초 기다린다. 다른 공고를 쥐지 않은 채 기다리므로 무관한 지원 요청을 막지 않는다. 그래도 공고나 지원을 잠그지 못하면 새 트랜잭션에서 그 공고의 대상을 `expireUnanswered`로 한 번 더 처리해 잠기지 않은 지원만 취소한다(더 기다리지 않는다). 모든 공고를 처리한 뒤 잠금에 실패한 공고에 대상이 남아 있으면 공고 id를 담은 예외를 던져 Step을 FAILED로 끝낸다. 사슬의 마지막이라 다른 Step은 막지 않는다. 같은 새벽의 자동 재실행이 이 Step만 다시 돌려 남은 지원을 취소한다. 그때까지 모두 실패하면 다음 날 자동 재실행이 다음 날짜의 1번보다 이 Step을 먼저 돌린다. 그때 잠금이 풀려 있으면 만료로 취소하고 알림을 보낸다. 그때도 잠겨 있다가 바로 풀리면 1번이 취소하고 만료 알림 대신 APPLICATION_RECRUITING_CLOSED 알림을 만든다(E-14). 공고 하나를 처리할 때마다 중지 요청을 확인한다. 대상이 없으면 0건으로 끝난다. Step은 트랜잭션 없이 돈다(`PROPAGATION_NOT_SUPPORTED`) |
| 7 | `GRADE` 등급 산정 | 청크 | 평소에는 지난 실행 뒤 실적이 바뀐 회원만 산정한다(증분). `GradeTargetPlanner`가 step을 시작할 때 대상을 정한다. 지난 실행은 기준일이 가장 늦은 지난 GRADE 실행이다. 지금 기준일이 그보다 앞서면 대상 없이 끝낸다. 지난 GRADE가 없거나 실패했거나 회원을 건너뛰었거나, 기준일이 지난 기준일과 같거나, 등급 정책이 바뀌었거나, 지난 기준일 뒤로 일요일이 지났으면 전체를 산정한다. 일요일 전체 산정은 증분 대상 밖에서 등급이 바뀐 회원 id를 WARN으로 남긴다. 전체 산정의 reader는 산정 대상 회원(REQUIREMENTS 3절 산정 기준)의 id를 `id > 마지막으로 읽은 id` 조건의 키셋 페이징으로 id 오름차순으로 읽는다. 페이지 크기는 청크 크기와 같은 500이다. reader는 `saveState=false`라 재시작하면 처음부터 다시 읽는다(재산정이 멱등이라 결과가 같다). writer는 step에서 등급 정책을 한 번 읽고, 청크마다 `GradeService#recalculateAll(memberIds, targetDate, policies)`를 부른다. 실적을 잠그지 않고 한 쿼리로 센 뒤, 계산한 등급이 현재와 다른 회원만 `WHERE id IN (...) ORDER BY id FOR UPDATE` 한 쿼리로 잠근다. 등급, 이력, 알림은 청크마다 모아 쓴다. 바뀌는 회원이 없는 청크는 `member`를 잠그지 않는다. 잠근 뒤 대상이 아니게 된 회원(`grade_locked_until`, 상태 변경)은 예외 없이 건너뛴 결과를 반환한다. 이것은 skip이 아니다. 청크 크기는 500이다. 한 청크가 `member` 여러 행을 FOR UPDATE로 잠그지만 id 오름차순으로만 잠그므로 잠금 순서 위반이 아니다. 잠금 예외가 나면 Spring Batch가 청크를 롤백하고 회원마다 새 트랜잭션으로 한 명씩 다시 처리한다. 다시 처리해도 잠금 예외가 난 회원만 건너뛴다 |
| 8 | `STATS` 통계 집계 | Tasklet | `AdminStatsService#aggregate(targetDate)` |
| 9 | `RESTORE_BLINDED` 임시 가림 복원 (E-33) | Tasklet | `JobService#restoreExpiredBlinds(targetDate)`, 이어서 `SeekerPostService#restoreExpiredBlinds(targetDate)`. 두 호출은 Tasklet Step 트랜잭션 하나에 참여한다. 앞 Step과 입력을 주고받지 않아 혼자 사슬 하나다. 대상은 `blinded_at`이 있고 HIDDEN이 아니며 검토 기한이 지난 글이라 다시 실행하면 남은 글만 처리한다 |
| 10 | `REMIND_WORK` 작업 전날 알림 (E-35) | Tasklet | `ApplicationService#remindWork(targetDate)`가 작업일이 `targetDate + 2일`이고 실행일(`todayKst()`)보다 뒤인 날짜를 고른 ACCEPTED 지원(공고 OPEN·CLOSED)의 작업자에게 `NotificationService#notifyEach`로 WORK_REMINDER를 만든다. 대상 조회가 이미 같은 `dedupe_key`의 알림이 있는 지원을 빼서 재실행이 멱등이다. 작업일이 실행일 이하이면(과거 targetDate의 수동 재실행) 만들지 않는다. 반환값은 만든 알림 수다 |
| 11 | `COLLECT_WEATHER` 예보 수집 (E-37) | Tasklet | `WeatherService#collect(todayKst())`. 대상 격자를 모으고 격자마다 `ForecastClient#fetch`로 받아 `weather_forecast`에 업서트한다. 마지막에 어제 이전 예보 행을 지운다. `readCount`는 상한으로 자른 뒤의 대상 격자 수, `writeCount`는 저장에 성공한 격자(이미 같은 발표가 있어 건너뛴 격자 포함) 수다. Step은 트랜잭션 없이 돌고(`PROPAGATION_NOT_SUPPORTED`) 격자마다 바로 커밋된다. 호출 실패(`ForecastException`)는 격자 단위로 건너뛰고 Step은 COMPLETED다. 연속 5번 실패하면 남은 격자를 부르지 않는다. 재실행은 같은 발표를 가진 격자를 부르지 않고 업서트가 행을 늘리지 않아 멱등이다 |
| 12 | `ALERT_WEATHER` 날씨 경보 (E-38) | Tasklet | `WeatherService#alert(todayKst())`. 저장된 예보로 작업일마다 판정하고 이유가 있으면 구인자와 수락된 작업자에게 `notifyEach`로 WEATHER_ALERT를 만든다. 반환값은 만든 알림 수다. 이미 같은 `dedupe_key`의 알림이 있는 회원은 대상 조회에서 빠져 재실행이 멱등이다 |
| 13 | `REENCRYPT_PHONE` 전화번호 재암호화 (PRV-01) | 청크 | reader는 `phone`이 NULL이 아니고 활성 버전 접두사(`v{활성 버전}:`)로 시작하지 않는 회원을 `id > 마지막으로 읽은 id` 키셋 페이징으로 id 오름차순 1,000건씩 읽는다(`saveState=false`, 암호화 TypeHandler를 쓰지 않는 원본 문자열). writer가 건마다 `UPDATE member SET phone = 새 암호문 WHERE id = ? AND phone = 읽은 원본`을 한다(본인·관리자의 동시 수정과 겹쳐도 새 값을 덮어쓰지 않는다. 바꾼 행이 0이면 건너뛴다). 평문은 그대로 암호화하고, 활성이 아닌 버전의 암호문은 그 버전 키로 복호화한 뒤 활성 버전으로 다시 쓴다. 목록에 없는 버전이면 예외로 Step이 FAILED다. 청크 크기 1,000은 `member` 행만 id 오름차순으로 잠근다. 예외로 처리 관리자 `member`를 구인자·작업자보다 먼저 잠그는 공고 내리기와는 관리자 id가 구인자나 ACCEPTED 작업자 id보다 크고 둘이 한 청크의 대상이면 교착할 수 있다. 대상이 남은 첫 이전과 키 교체 때만 생기고, 관리자 요청은 409 CONFLICT_RETRY, 또는 이 Step이 FAILED가 된다. 값은 유실되지 않고 다시 실행하면 남은 행만 처리하므로 받아들인다. skip은 없다 |
| 14 | `REENCRYPT_HISTORY_PHONE` 변경 이력의 전화번호 재암호화 (PRV-01) | 청크 | 방식은 13번과 같다. reader는 `member_history.changes`의 `phone` before·after 중 하나라도 null이 아니고 활성 버전 접두사로 시작하지 않는 행을 id 키셋으로 1,000건씩 읽는다(JSON 원본 문자열). writer가 건마다 두 값을 활성 버전으로 바꿔 `UPDATE member_history SET changes = 새 값 WHERE id = ? AND changes = 읽은 원본`을 한다(사이에 탈퇴 처리가 값을 null로 지웠으면 0행이라 지운 번호를 되살리지 않는다). `member_history` 행만 id 오름차순으로 잠근다. skip은 없다 |
| 15 | `PURGE_WITHDRAWN` 탈퇴 회원 파기 (PRV-04, E-39) | 청크 | `MemberService#findPurgeTargets(targetDate)`가 돌려준 회원 id를 읽어 writer가 `PurgeWithdrawnService#purge(memberId, targetDate)`(batch 패키지)를 부른다. 청크 크기는 1이라 회원 한 명이 트랜잭션 하나다. 한 회원의 순서는 (1) `JobService#lockPostsOfPoster`가 그 회원이 구인자인 공고를 id 오름차순 FOR UPDATE로 잠그고 id를 돌려준다. (2) `MemberService#lockForPurge`가 그 `member`를 FOR UPDATE로 잠그고 대상인지 다시 확인한다(아니면 여기서 끝낸다). (3) `JobOfferService`(구인자가 보낸 제안 `message`), `FavoriteWorkerService`(구인자·작업자 어느 쪽이든 담기 행 삭제), `JobService#clearPosts`(공고 내용·좌표·주소·사진 행, 공고 문의의 답변), `JobService#clearQuestionsOf`(쓴 문의 내용), `SeekerPostService`(구직 글 `intro`), `ReviewService`(평가 `comment`), `NotificationService`(알림 삭제), `PushSubscriptionService#deleteOf`(구독과 수신 설정 삭제)가 각자 도메인의 행을 바꾼다. (4) `MemberService#markPurged`가 `region_code`를 NULL로 하고 `purged_at`을 채운다. batch가 모든 도메인을 호출하고 반대 방향 호출은 없다. 잠금 순서("동시성")를 따르므로 건마다 나눈다. 저장 파일 삭제는 `AFTER_COMMIT`이다(사진 삭제와 같다). skip 대상은 `BusinessException`이고 한도는 100건이다. 같은 targetDate로 다시 돌리면 `purged_at`이 있는 회원은 대상이 아니다 |
| 16 | `PURGE_NOTIFICATIONS` 알림 보관 기간 정리 (BAT-01, E-19, E-35) | Tasklet(1,000행마다 커밋) | `DailyBatchTasks#purgeNotifications`가 `NotificationService#purgeExpired(targetDate, 1000)`을 되풀이해 부른다. 한 번이 트랜잭션 하나다. 지운 행이 1,000보다 적으면 끝낸다(`RepeatingCountingTasklet`). 먼저 보관 기간이 지난 SENT·SKIPPED·FAILED 발송 기록을, 다음에 보관 기간이 지난 알림을 지운다. PENDING 발송 기록은 알림과 같은 90일이 지나면 지운다. 기준이 targetDate라 같은 targetDate로 다시 돌리면 지울 행이 없다. 중간에 실패하면 커밋한 묶음은 지워진 채 남고 재시작이 이어서 지운다. 다른 Step과 입력을 주고받지 않아 혼자 사슬 하나로 맨 뒤에 둔다 |

### 오류 처리
- `AUTO_ATTENDANCE`는 `BusinessException`과 `PessimisticLockingFailureException`을 skip한다. 잠금 예외가 난 건은 새 트랜잭션에서 한 번 더 처리하고, 또 나면 건너뛴다. 건너뛴 지원은 다음 일 배치가 다시 대상으로 고른다. skip 한도는 둘을 합쳐 100건이고, skip한 건마다 대상 id와 오류 코드를 WARN 로그로 남긴다. 한도를 넘으면 Step이 FAILED다.
- `GRADE`는 `PessimisticLockingFailureException`(교착, 잠금 대기 초과와 그 부모)만 skip한다. 한도는 10명(`GRADE_SKIP_LIMIT`)이고, 건너뛴 회원마다 id와 예외 클래스 이름을 WARN 로그로 남긴다. 11명째에서 Step이 FAILED다. 건너뛴 회원의 등급은 그대로 남고, 다음 일 배치가 대상 전체를 산정하면서 다시 산정한다. `BusinessException`은 skip하지 않는다. 등급 재계산 경로에 이 예외를 던지는 코드가 없다.
- 위에서 정하지 않은 예외(그 밖의 DB 오류 등)는 skip하지 않고 Step을 FAILED로 끝낸다. 뒤 Step이 도는지는 위 "Step"의 사슬 규칙을 따르고 Job은 FAILED다.
- 모든 Step은 행 잠금을 3초까지만 기다린다("설정값"). 잠금 예외를 skip하지 않는 Step은 3초 뒤 FAILED가 되고 자동 재실행이 다시 처리한다.
- Job이 COMPLETED가 아니면 기준일과 COMPLETED가 아닌 Step 이름을 ERROR 로그 한 줄로 남긴다. skip이 있는 Step은 이름과 skip 수를 WARN 로그로 남긴다.
- 실행 목록의 skipCount는 read·process·write skip 수의 합이다.
- Tasklet Step(1, 4, 5, 6, 8, 9, 10, 11, 12, 16)은 skip이 없다(11번은 아래 예외). 예외가 나면 그 Step이 FAILED다.
- 청크 Step의 건수: readCount는 reader가 읽은 대상 수다. writeCount는 skip되지 않고 처리한 건수다. `GRADE`는 등급이 바뀌었는지와 무관하게 `recalculateAll`이 예외 없이 끝난 회원 수(건너뛴 결과 포함), `AUTO_ATTENDANCE`는 skip되지 않고 처리한 지원 수다.
- Tasklet Step은 처리 건수를 `StepContribution`의 read·write 건수에 같은 값으로 넣는다. `CLOSE_RECRUITING`은 `closeExpired`, `cancelAppliedOfStartedJobs`, `cancelOfferedOfStartedJobs` 반환값의 합, `ATTENDANCE_NOTICE`는 `noticeAutoAttendance` 반환값, `COMPLETE_POSTS`는 `completeFinished` 반환값, `RETRY_EXPIRE_APPLICATIONS`는 취소한 지원 수(FAILED로 끝나도 커밋한 수를 남긴다), `STATS`는 계산한 REGION 코드 수(`aggregate` 반환값), `RESTORE_BLINDED`는 두 `restoreExpiredBlinds` 반환값의 합, `REMIND_WORK`와 `ALERT_WEATHER`는 만든 알림 수, `PURGE_NOTIFICATIONS`는 지운 발송 기록과 알림 수의 합(묶음마다 더한다), `COLLECT_WEATHER`는 위 표 11번의 두 값이다. 처리한 건이 없으면 0이다.

- `EXPIRE_APPLICATIONS`는 skip이 없는 청크 Step이다. 예외가 나면 Step이 FAILED다. readCount는 reader가 읽은 대상 수, writeCount는 취소한 지원 수(잠근 뒤 건너뛴 건과 공고나 지원이 잠겨 뺀 건 제외)다. 뺀 건은 skipCount에 세지 않고 WARN 로그로만 남긴다.
- `REENCRYPT_PHONE`, `REENCRYPT_HISTORY_PHONE`, `PURGE_WITHDRAWN`은 청크 Step이다. 앞의 둘은 skip이 없고 예외가 나면 Step이 FAILED다. 건수는 readCount가 읽은 행 수, writeCount가 바꾼 행 수(동시 수정으로 건너뛴 건 제외)다. `PURGE_WITHDRAWN`은 `BusinessException`만 skip하고(한도 100건, skip한 건마다 회원 id와 오류 코드를 WARN 로그로 남긴다) writeCount는 `purged_at`을 채운 회원 수다.

### STATS
- `stat_date = targetDate`인 행을 REGION 공통코드 전부(`use_yn` 무관)에 대해 다시 계산해 `INSERT... ON DUPLICATE KEY UPDATE`로 덮어쓴다. 0건인 지역도 0으로 행을 둔다.
- `posted_count`, `headcount_sum`, `accepted_count`는 첫 작업일이 targetDate인 OPEN·CLOSED·COMPLETED 공고(E-09, HIDDEN 제외)를 공고의 `region_code`로 묶는다. `headcount_sum`은 공고마다 `headcount × 작업일 수`, `accepted_count`는 공고의 `job_post_date.accepted_count` 합이다(인일).
- `application_count`는 `applied_at`의 날짜가 targetDate인 지원, `settlement_amount`는 `created_at`의 날짜가 targetDate인 정산을 공고의 `region_code`로 묶는다.
- 통계 조회의 매칭률은 기간 합계로 `ROUND(SUM(accepted_count) * 100 / SUM(headcount_sum), 1)`이다. 반올림은 HALF_UP(REQUIREMENTS 3절 산정 기준)이고, 분모가 0이면 0.0이다. Java에서 계산하면 `BigDecimal`과 `RoundingMode.HALF_UP`을 쓴다.

## 외부 알림
알림을 만드는 트랜잭션이 발송 대기 행(outbox)을 함께 남긴다. 스케줄러가 30초마다 이 행을 읽어 Web Push로 보낸다. 업무 처리는 푸시 서비스의 상태에 영향을 받지 않는다.

- 보내기 직전에 시도 횟수를 조건부 UPDATE로 늘린다. 성공한 쪽만 보내므로 서버가 여러 대여도 같은 시도를 두 번 보내지 않는다.
- 일시 실패는 5번째 시도까지 다시 보낸다. 사라진 구독은 지운다.
- 종료가 시작되면 보내던 알림까지만 처리한다. 함께 보내는 수와 가져가는 방식을 고른 이유는 아래 [푸시](#푸시)에 있다.

## 설정값
| 이름 | 값 | 적용 위치 |
|---|---|---|
| 외부 포트 | 호스트 80 → nginx 컨테이너 8080 | compose |
| 외부 포트 (prod) | 호스트 443 → nginx 컨테이너 8443(TLS), 호스트 80 → 컨테이너 8080(ACME, `/healthz`, 나머지는 HTTPS로 301) | prod override `deploy/docker-compose.prod.yml`(이미지 태그, 443 publish, `deploy/nginx.prod.conf`·인증서·webroot 마운트), `deploy/nginx.prod.conf` |
| TLS (prod) | Let's Encrypt 인증서. 컨테이너 `/etc/nginx/certs/fullchain.pem`, `/etc/nginx/certs/privkey.pem`(호스트 `deploy/certs/`). `ssl_protocols TLSv1.2 TLSv1.3` | `deploy/nginx.prod.conf` |
| backend 포트 | 8080, 호스트에는 `127.0.0.1:8080` | compose, Spring |
| 요청 전체 크기 | 64KB. 사진 업로드(`/api/jobs/{id}/files`)만 10MB | nginx `client_max_body_size`(server 수준 `64k`, 업로드 location `10m`), Spring multipart `max-request-size 10MB` |
| 폼 본문 필터 | 끈다. Spring이 PUT·PATCH·DELETE의 폼 본문을 보안 필터보다 먼저 통째로 메모리에 읽는 필터다. 폼을 받는 API가 없다 | Spring(`spring.mvc.formcontent.filter.enabled: false`) |
| multipart의 파일이 아닌 필드 | 요청마다 합쳐서 64KB. 메모리에 올라가는 값이다. 넘으면 413 PAYLOAD_TOO_LARGE이고 파일에는 적용되지 않는다 | Spring(`server.tomcat.max-http-form-post-size`) |
| JSON 문자열 하나의 길이 | 16,384자. 넘으면 읽기를 멈추고 400 INVALID_INPUT(fieldErrors는 빈 배열)이다. 가장 긴 입력은 공고 설명 2,000자다 | Spring(`spring.jackson.factory.constraints.read.max-string-length`) |
| IP마다 동시에 처리하는 요청 | `/api/` 20개, 사진 조회(`/api/files/`)는 따로 20개. 넘으면 429 TOO_MANY_REQUESTS. 요청 헤더를 다 읽은 때부터 응답을 다 보낼 때까지 센다. 사진은 한꺼번에 11개까지 바로 처리하고 나머지는 초당 200개씩 차례로 처리한다. 기다리는 요청은 90개까지이고 20개에 세지 않는다. 기다릴 자리가 없거나 차례가 왔을 때 20개가 차 있으면 429다 | `frontend/nginx-main.conf`, `frontend/nginx-common.conf`(`limit_conn`, `limit_req`) |
| 파일당 크기 | REQUIREMENTS 6절 | Spring multipart `max-file-size` |
| Tomcat `max-swallow-size` | 11MB (요청 한도보다 크게 둔다. 작으면 한도를 조금 넘는 요청에서 413 대신 연결이 끊긴다) | Spring |
| 세션 유휴 만료 | 30분 | Spring `server.servlet.session.timeout` |
| 세션 쿠키 | `JSESSIONID`, HttpOnly, SameSite=Lax, Path=/, Secure는 prod에서만 켠다. backend는 `X-Forwarded-Proto`를 해석하지 않아 요청이 HTTPS인지 모르므로 설정으로 켠다: 세션은 `server.servlet.session.cookie.secure`, `XSRF-TOKEN`은 `CookieCsrfTokenRepository#setCookieCustomizer`. 값은 설정 `farmlink.cookie-secure`(prod `true`, 그 밖 `false`) 하나에서 읽는다 | Spring |
| CSRF | `csrf.csrfTokenRepository(repo)`와 `csrf.csrfTokenRequestHandler(handler)`로 설정한다. `repo`는 `CookieCsrfTokenRepository.withHttpOnlyFalse()`에 `setCookieCustomizer`를 적용한 것이다. `handler`는 `common/security`에 두는 SPA용 `CsrfTokenRequestHandler`다. `CsrfTokenRequestAttributeHandler`(평문)를 상속해 응답마다 토큰을 로드한다. 토큰은 헤더에서만 읽는다. 기본 동작대로 요청 파라미터까지 찾으면 Tomcat이 인증 전에 multipart 본문을 임시 파일로 푼다. 토큰은 XOR로 가리지 않는다. 그래서 `GET /api/auth/csrf` 본문의 `token`과 `XSRF-TOKEN` 쿠키 값이 같고 헤더에는 둘 중 어느 것을 넣어도 된다. `csrf.spa()`는 저장소를 새로 만들어 쿠키 설정을 덮을 수 있으므로 쓰지 않는다. 쿠키 `XSRF-TOKEN`(HttpOnly=false, SameSite=Lax, Path=/, Secure는 세션 쿠키와 같다), 헤더 `X-XSRF-TOKEN` | Spring, 프론트 |
| 접근 기록을 남기는 조회 | 회원 상세(`GET /api/admin/members/{id}`)와 회원·정산 엑셀은 관리자이면서 `Sec-Fetch-Site: same-origin`인 요청만 받는다. 아니면 403 FORBIDDEN이다. HEAD도 같다. 기록을 남기는 GET을 더하면 `SecurityConfig`의 경로 목록에도 더한다 | Spring, 프론트 |
| 허용 Host | `farmlink.allowed-hosts` ← 환경 변수 `ALLOWED_HOSTS`(쉼표 구분). local·demo·e2e·test 기본값 `localhost,127.0.0.1`. 이 기본값은 base compose가 `ALLOWED_HOSTS: ${ALLOWED_HOSTS:-localhost,127.0.0.1}`로 컨테이너 환경에 넣고, Spring도 같은 값을 `farmlink.allowed-hosts`의 기본값으로 둔다. prod는 `${APP_DOMAIN}` 하나만이다. prod의 기동 실패는 override의 `${APP_DOMAIN:?}` 보간 실패를 말한다. Spring도 `farmlink.allowed-hosts`가 비면 프로필과 상관없이 방화벽 빈 생성에서 기동이 실패한다(compose 밖에서 띄울 때의 안전망). 포트는 비교하지 않는다. 항목은 호스트 이름만 적는다. `:`(포트)나 `/`가 든 항목이 있으면 모든 요청이 400이 되므로 같은 자리에서 기동이 실패한다. backend healthcheck는 컨테이너 환경 변수의 첫 값 `$${ALLOWED_HOSTS%%,*}`를 Host 헤더로 보낸다 | Spring, compose, compose healthcheck |
| 목록 쿼리 DTO 문서화 | `springdoc.default-flat-param-object: true`. 컨트롤러가 `@Valid PageRequest`처럼 받은 복합 쿼리 DTO의 필드를 각각 쿼리 파라미터로 문서에 보인다(`@ParameterObject`를 따로 붙이지 않는다). 모든 복합 쿼리 DTO에 적용된다 | Spring(springdoc) |
| 로그인 잠금 (MEM-09) | 5회 연속 실패, 10분. 로그인은 정규화한 이메일과 IP의 짝마다, 비밀번호 변경과 탈퇴의 현재 비밀번호 확인은 회원 id와 IP의 짝 하나로 함께, 관리자 인증번호는 회원 id 하나로 따로 센다. 마지막 실패 뒤 10분 동안 실패가 없으면 횟수를 잊는다. backend 메모리에서 세고 다시 띄우면 사라진다 | Spring(`farmlink.login-lock`, `PasswordAttemptLimiter`) |
| IP별 하루 가입 수 | 20건. KST 날짜마다 메모리에서 센다. test·e2e·local·demo 프로필은 100000. 넘으면 429 SIGNUP_LIMIT | Spring(`farmlink.signup.daily-per-ip`) |
| 비밀번호 해시 계산 | 동시에 2개, 기다리는 시간 3초. 계산과 차례는 모든 종류가 함께 쓴다. 자리(계산 중이거나 차례를 기다리는 요청)는 종류마다 따로 센다. 로그인 22개(계산 2개와 대기 20개), 가입 2개, 로그인한 회원·관리자 작업(비밀번호 변경, 탈퇴, 관리자의 회원 등록과 임시 비밀번호 발급) 2개다. 그 종류의 자리가 없거나 3초 안에 차례가 오지 않으면 503 SERVICE_UNAVAILABLE | Spring(`farmlink.password-hash`) |
| 계정 요청 제한 | 로그인, 가입, 비밀번호 변경, 탈퇴, 비밀번호 재설정 요청. IP마다 초당 1번, 한꺼번에 21번까지. 다섯 요청을 함께 센다. 넘으면 429 TOO_MANY_REQUESTS | `frontend/nginx-main.conf`, `frontend/nginx-common.conf`(`limit_req`) |
| 임시 비밀번호 (MEM-11) | 12자. 영문 소문자와 숫자만 쓰고 각각 1자 이상 넣는다(REQUIREMENTS 6절 password 규칙을 만족한다). `SecureRandom`으로 만든다 | Spring(`MemberAccountService`) |
| 임시 비밀번호 유효 시간 (MEM-11) | 발급 뒤 24시간. 지나면 맞는 비밀번호로도 로그인이 403 TEMPORARY_PASSWORD_EXPIRED다 | Spring(`Member.TEMPORARY_PASSWORD_VALIDITY`) |
| 관리자 인증번호 (MEM-13) | RFC 6238 TOTP. HMAC-SHA1, 6자리, 30초 간격, 앞뒤 한 간격까지 받는다. 비밀값은 `SecureRandom` 20바이트이고 발급자 이름은 `farmlink`다. 전화번호와 같은 키와 형식으로 암호화해 저장한다. 한 번 받은 간격 이하는 다시 받지 않는다. 등록 강제는 `farmlink.admin.otp-required`(기본 참, demo·e2e 거짓)다 | Spring(`Totp`, `OtpSecretCipher`, `farmlink.admin.otp-required`) |
| 요청 ID | `X-Request-Id`는 `[A-Za-z0-9-]{1,64}`만 받는다. 없거나 형식이 다르면 UUID v4를 만든다(거절하지 않는다). 응답 헤더로 돌려준다. 필터는 `springSecurityFilterChain`보다 앞(가장 높은 우선순위)이다. nginx는 같은 형식의 값을 받으면 그대로 쓰고 없으면 `$request_id`로 만들어 backend에 넘기고 접근 로그에 남긴다. 응답 헤더는 backend가 만든 응답에만 붙고 nginx·HTTP 파서가 만든 응답에는 없다. 필터는 ERROR·ASYNC 디스패치에서도 돈다. 처음 정한 값을 요청 속성에 두고 다시 디스패치될 때 그 값을 MDC에 다시 넣는다. MDC는 각 디스패치가 끝날 때 지운다 | Spring 필터 |
| 로그 패턴 | `%d{yyyy-MM-dd'T'HH:mm:ss.SSSXXX} %-5level [%X{requestId}] %logger{36} - %msg%n`, 모든 프로필 같음 | logback |
| nginx 접근 로그 | 시각(`$time_iso8601`), 요청 줄, 상태, 크기, Referer, 걸린 시간(`request_time`, `upstream_time`), 요청 ID(`request_id`). 요청 주소나 Referer에 `admin`이 있으면 `?` 뒤를 빼고 남긴다. 시각은 backend와 같은 한국 시각이고 오프셋을 적는다 | `frontend/nginx-main.conf`(`log_format`), `frontend/Dockerfile`(`TZ=KST-9`) |
| nginx 오류 로그 | `/api/admin/` 요청은 `crit`부터만 남긴다. 형식을 바꿀 수 없어 요청 주소의 검색어가 그대로 적히기 때문이다. 그 요청이 실패한 것은 접근 로그의 상태와 요청 ID로 찾는다 | `frontend/nginx-common.conf` |
| 트랜잭션 격리 수준 | READ COMMITTED. `spring.datasource.hikari.transaction-isolation=TRANSACTION_READ_COMMITTED`. 테스트(Testcontainers)도 같은 설정을 쓴다. 드라이버는 세션 상태를 기억해 쓴다(`data-source-properties.useLocalSessionState=true`). autocommit, 격리 수준, 읽기 전용 여부를 SQL로 바꾸지 않는다 | Spring |
| 잠금 대기 시간 | `innodb_lock_wait_timeout` 3초. 모든 DB 커넥션에 같다(`spring.datasource.hikari.connection-init-sql`) | Spring |
| DB 커넥션 풀 | 10개, 커넥션 대기 5초(`spring.datasource.hikari.maximum-pool-size`, `connection-timeout`). 잠금 대기 3초보다 길게 둔다 | Spring |
| nginx 연결 | 작업 프로세스 2개가 512개씩(`worker_connections`), TLS를 맺고 요청 헤더를 받는 시간 10초(`client_header_timeout`), 이용자의 쉬는 연결을 닫는 시간 15초(`keepalive_timeout`), backend로 가는 연결 100개(`max_conns`), 여는 파일 4,096개(`ulimits.nofile`), 평문 HTTP의 클라이언트 쪽 소켓 송신 버퍼 64k(`listen`의 `sndbuf`) | `frontend/nginx-main.conf`, `frontend/nginx.conf`, `deploy/docker-compose.yml`. `max_conns`와 `error_page`는 운영도 같은 파일을 읽는다. TLS의 `sndbuf`도 64k이고 nginx 버퍼를 함께 줄인다 |
| IP마다 연결 (prod) | 100개. 80과 443을 함께 세고 넘으면 버린다 | 서버 방화벽의 `DOCKER-USER`, `deploy/farmlink-connlimit.service` |
| 요청 스레드 | 50개(`server.tomcat.threads.max`). 넘는 요청은 Tomcat의 대기열에서 기다리고, 60초 안에 답이 없으면 nginx가 503을 돌려준다 | Spring |
| 컨테이너 메모리 (prod) | mysql 410 MB, backend 830 MB, nginx 128 MB(2 GiB 인스턴스). MySQL은 `performance_schema`를 끄고 로그 버퍼를 16 MB로 둔다. backend의 최대 힙은 상한의 30%, `MALLOC_MMAP_THRESHOLD_`는 131072. mysql과 backend 모두 `MALLOC_ARENA_MAX`는 2 | prod override `deploy/docker-compose.prod.yml` |
| 일 배치 스케줄 | `farmlink.batch.cron` = `0 10 0 * * *` (매일 00:10). test·e2e 프로필은 `-`이고, 그때는 기동 때 채우기도 하지 않는다 | Spring `@Scheduled` |
| 일 배치 자동 재실행 | `farmlink.batch.retry-cron` = `0 40 0-2 * * *` (매일 00:40, 01:40, 02:40). test·e2e 프로필은 `-` | Spring `@Scheduled` |
| 빠진 날짜를 보는 기간 | 어제부터 7일(`DailyBatchLauncher.MISSING_DAYS`) | 코드 상수 |
| 푸시 발송 주기 | `farmlink.push.poll-ms` = 30000 (고정 지연, 첫 실행도 기동 뒤 같은 시간을 기다린다). 50건씩 읽어 보낼 행이 없어질 때까지 이어서 처리한 뒤 쉰다. test 프로필은 86400000으로 두어 시험이 직접 부른다 | `PushOutboxSender`의 `@Scheduled(fixedDelayString)` (REQUIREMENTS E-35) |
| 푸시 재시도 | 최대 5번째 시도, 시도 사이 1분·5분·30분·2시간(`farmlink.push.retry-minutes` = `1,5,30,120`). 푸시 보관 시간(TTL) 24시간 | `PushOutboxSender`, `WebPushChannel` |
| 푸시 연속 실패 상한 | 알림 5건(결과가 나온 순서). 닿으면 그 주기의 재시도를 끝내고 다음 주기의 재시도는 1건만 확인한다. 처음 보내는 알림은 멈추지 않는다 | `PushOutboxSender` |
| 푸시 동시 발송 수 | `farmlink.push.concurrency` = 8. 서버 한 대의 값이다. 커넥션 풀 10개보다 작게 둔다. 1보다 작으면 기동하지 않는다 | `PushOutboxSender` |
| 푸시 `Retry-After` | 1시간까지 따른다. 429에 없으면 60초. 쉬는 단위는 endpoint 호스트 | `WebPushChannel`이 읽고 `PushOutboxSender`가 그 호스트의 행을 미룬다. `send_after` + 24시간을 넘겨 미루게 되거나 이미 넘었으면 보내지 않고 FAILED다 |
| 푸시 일 배치 알림 발송 시각 | `farmlink.push.batch-send-hour` = 9 (KST 09:00) | `NotificationService`가 outbox의 `send_after`를 정할 때 (REQUIREMENTS E-35) |
| 푸시 endpoint 허용 호스트 | `farmlink.push.allowed-hosts` = `fcm.googleapis.com, web.push.apple.com, updates.push.services.mozilla.com, push.services.mozilla.com, notify.windows.com`. 적힌 호스트와 그 하위 도메인만 받는다 | `PushSubscriptionService` (REQUIREMENTS E-36) |
| 푸시 채널 | prod만 `WebPushChannel`, local·demo·e2e·test는 `RecordingPushChannel`(최근 100건만 쌓는다) | 프로필별 빈 |
| 푸시 요청 시간 제한 | 연결 3초, 응답 5초, 리다이렉트 안 따름 | `WebPushChannel` |
| 스케줄러 스레드 | `spring.task.scheduling.pool.size` = 2. 푸시 발송이 일 배치 시작을 막지 않게 한다 | `application.yml` |
| 날씨 호출 시간 제한 | 연결 3초, 읽기 5초. 한 쪽은 본문까지 합쳐 8초(`farmlink.weather.connect-timeout-ms` = 3000, `read-timeout-ms` = 5000) | `KmaForecastClient` |
| 날씨 API 주소 | `farmlink.weather.base-url` = `https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0` | `KmaForecastClient` |
| 날씨 한 실행 격자 상한 | `farmlink.weather.max-grids` = 1000 | `WeatherService#collect` (REQUIREMENTS E-37) |
| 날씨 연속 실패 상한 | 5번. 넘으면 그 실행에서 더 부르지 않는다 | `WeatherService#collect` |
| 날씨 예보 클라이언트 | prod만 `KmaForecastClient`, local·demo·e2e·test는 `FakeForecastClient`이고 `farmlink.weather.service-key`는 `fake`다 | 프로필별 빈 |
| 전화번호와 관리자 인증 비밀값 암호화 (PRV-01, MEM-13) | AES-256-GCM, IV 12바이트(값마다 `SecureRandom`), 태그 128비트. 저장 형식 `v{버전}:{base64(IV + 암호문 + 태그)}`. 키 목록 `farmlink.privacy.keys` ← 환경 변수 `PRIVACY_ENCRYPTION_KEYS`(`버전=base64(32바이트)`를 쉼표로 이은 목록, 예 `1=...,2=...`), 활성 버전 `farmlink.privacy.active-key-version` ← `PRIVACY_ACTIVE_KEY_VERSION`. 활성 버전의 키가 목록에 없거나 키 길이가 32바이트가 아니면 기동이 실패한다. 전화번호는 일 배치가 한 번에 1,000건씩, 인증 비밀값은 그 관리자의 로그인이 활성 버전으로 옮긴다 | Spring(`common/privacy`의 `PhoneCipher`, `member/service`의 `OtpSecretCipher`) |
| 탈퇴 회원 파기 (PRV-04) | 보관 30일 = REQUIREMENTS 6절 "탈퇴 회원 보관 기간". 파기 대상 목록은 REQUIREMENTS E-39 | Spring(`PURGE_WITHDRAWN`) |
| 알림·발송 기록 보관 (BAT-01) | 알림 90일 = REQUIREMENTS 6절 "알림 보관 기간"(`NotificationService.NOTIFICATION_RETENTION_DAYS`), SENT·SKIPPED·FAILED 발송 기록 30일 = "발송 기록 보관 기간"(`OUTBOX_RETENTION_DAYS`), PENDING 발송 기록은 알림과 같은 90일. 한 트랜잭션에 1,000행(`DailyJobConfig.PURGE_NOTIFICATIONS_CHUNK_ROWS`) | Spring(`PURGE_NOTIFICATIONS`) |
| 시간대 | JVM `-Duser.timezone=Asia/Seoul`(컨테이너, 테스트, bootRun), MySQL `--default-time-zone=+09:00`, Jackson Asia/Seoul, JDBC `connectionTimeZone=Asia/Seoul`(환경 변수 `DB_URL`). 테스트 MySQL도 compose와 같은 문자셋(utf8mb4)·정렬(utf8mb4_0900_ai_ci)·시간대 | JVM, MySQL |
| 카카오 지도 키 (JOB-08) | 프론트가 쓰는 카카오 JavaScript 키다. Vite 환경 변수 `VITE_KAKAO_MAP_KEY`로 빌드 때 번들에 들어간다(`import.meta.env.VITE_KAKAO_MAP_KEY`). 저장소에 올리지 않는다. 사람이 Kakao Developers에서 앱을 만들어 JavaScript 키를 발급하고 "앱 > 플랫폼 키 > JavaScript 키"의 "JavaScript SDK 도메인"에 `http://localhost`(compose), `http://localhost:5173`(Vite 개발 서버)과 배포 도메인(`https://${APP_DOMAIN}`)을 등록하고, "카카오맵 > 사용 설정"을 ON으로 한다(2024-12-01 뒤에 만든 앱은 이 설정이 없으면 지도 API를 거절한다). 도메인이 등록되지 않으면 SDK가 거절한다. SDK는 `https://dapi.kakao.com/v2/maps/sdk.js?appkey=…&libraries=services&autoload=false`로 지도 화면에 처음 들어갈 때 불러온다. 키가 비어 있어도 앱은 뜨고 지도 화면만 SDK 오류 안내를 보인다 | 프론트 빌드(Dockerfile `ARG`), compose `build.args`, CI 이미지 빌드, Vite 개발 서버(`frontend/.env.local`) |
| 보안 헤더 (prod) | 모든 HTTPS 응답에 `Strict-Transport-Security: max-age=86400`. nginx가 주는 HTML에는 `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: strict-origin`을 더한다. 주소 전체를 보내면 관리자 화면의 검색어가 API 요청의 Referer로 nginx 오류 로그에 남는다. 이 값만 로컬(`frontend/nginx.conf`)에도 둔다. API 응답의 헤더는 Spring이 보낸다. 사진은 nginx가 보내므로 같은 값을 nginx가 붙인다 | `deploy/nginx.prod.conf` |
| 컨테이너 로그 (prod) | 컨테이너마다 20 MB 파일 5개 | `deploy/docker-compose.prod.yml` |
| 백업 (prod) | `~/farmlink-backup/<날짜-시각>/`에 DB와 사진을 함께 둔다. 최근 3개를 남긴다(`BACKUP_DIR`, `BACKUP_KEEP`). 매일 한국 시각 04:40의 자동 백업은 backend를 멈추지 않고 `daily/`에 최근 7개를 남긴다 | `deploy/backup.sh`, `deploy/restore.sh`, `deploy/farmlink-backup.timer` |
| 성공 신호 (prod) | 어제 기준일의 일 배치가 COMPLETED로 끝나면 `DAILY_BATCH_PING_URL`을, 자동 백업이 성공하면 `BACKUP_PING_URL`을 GET으로 부른다. 제한 시간은 10초다. 주소가 비면 부르지 않는다. 부르지 못해도 작업의 결과는 바뀌지 않고 주소 없이 경고만 남긴다. 신호가 없으면 서버 밖의 확인 서비스가 메일을 보낸다 | `DailyBatchSuccessSignal`, `deploy/backup.sh` |
| MySQL 바이너리 로그 | 끔(`--skip-log-bin`) | `deploy/docker-compose.yml` |
| 종료 유예 (prod) | backend 40초, mysql 60초 | `deploy/docker-compose.prod.yml` |
| CSP | 지금 응답 헤더에 Content-Security-Policy가 없다(nginx·backend 모두). 그래서 카카오 SDK 스크립트(`dapi.kakao.com`)와 타일·이미지 요청은 nginx 설정을 바꾸지 않아도 된다. CSP를 도입하면 그때 `script-src`·`img-src`·`connect-src`에 카카오 도메인을 넣는다 | nginx |

## 품질 검사
GitHub Actions가 PR마다 아래를 돌린다.

| 검사 | 도구 |
|---|---|
| 백엔드 테스트 | JUnit 6, Testcontainers(MySQL 8.4) |
| 구조 규칙 | ArchUnit |
| 프론트 테스트, 형식, 타입 | Vitest, ESLint, Prettier, tsc |
| E2E | Playwright. Compose로 띄운 전체 구성에서 돈다 |
| 요구사항 추적 | 필수 요구사항마다 ID를 적은 테스트가 있는지 검사한다 |

### 테스트 종류와 수
| 종류 | 수 | 보는 것 |
|---|---|---|
| 백엔드 | 클래스 470개, 메서드 3,394개 | 업무 규칙, API, 권한. DB를 쓰는 테스트는 실제 MySQL(Testcontainers)에서 돈다 |
| 그중 동시성 | 클래스 50개 | 수락, 취소, 정지, 배치가 겹칠 때의 결과 |
| 프론트(Vitest) | 파일 133개, 테스트 2,058개 | 화면과 입력 |
| E2E(Playwright) | 16개 | 브라우저에서 이어지는 주요 흐름 |

수는 커밋 `f5dbda4a`에서 셌다. 프론트와 E2E는 [그 커밋의 CI](https://github.com/calmfrug/farmlink/actions/runs/52097308294)가 실행한 수이고, 백엔드는 [테스트 소스](https://github.com/calmfrug/farmlink/tree/f5dbda4a/backend/src/test/java/com/farmlink)의 클래스와 메서드 수다.

동시성은 두 가지 방법으로 본다.
- 한꺼번에 보내기: 자리가 하나 남은 공고에 [수락 100건을 동시에](https://github.com/calmfrug/farmlink/blob/f5dbda4a/backend/src/test/java/com/farmlink/application/ApplicationAcceptConcurrencyTest.java) 보내 1건만 성공하고 99건이 409인지 본다.
- 순서를 정해 겹치기: 먼저 온 요청이 행을 잠근 채 멈추고, 늦은 요청이 그 잠금까지 온 뒤에 이어 간다. 우연히 겹치기를 기대하지 않는다.

잠금 순서, 계층 의존, 다른 도메인의 테이블 쓰기 금지는 [구조 테스트](https://github.com/calmfrug/farmlink/tree/f5dbda4a/backend/src/test/java/com/farmlink/architecture)가 검사한다.

### 테스트 실행
백엔드 테스트는 Testcontainers로 MySQL을 띄우므로 Docker가 필요하다. 프론트는 Node 22.22.2 이상이 필요하다.

```bash
(cd backend && ./gradlew test)
(cd frontend && npm ci && npm test -- --run)
python3 .github/scripts/check_traceability.py
```

E2E는 시연 데이터가 없는 `e2e` 프로필의 빈 DB에서 돈다. **`down -v`는 로컬 DB를 지운다.**

```bash
docker compose -f deploy/docker-compose.yml down -v
(cd backend && ./gradlew bootJar)
SPRING_PROFILES_ACTIVE=e2e docker compose -f deploy/docker-compose.yml up -d --build --wait
(cd frontend/e2e && npm ci && npx playwright install chromium && npm test)
```

## 어려웠던 점
**로그인이 몰리면 상관없는 공고 목록이 느려졌다.** 처음에는 CPU가 모자란 것으로 봤다. 로그인은 트랜잭션 안에서 비밀번호 해시를 계산하는 동안 DB 커넥션을 쥐고 있었다. 세 가지를 함께 바꿨다. 해시를 트랜잭션 밖으로 옮기고, 동시에 두 개까지만 계산하고, 필요 없는 UPDATE를 뺐다. 성공한 로그인은 초당 약 30건으로 전과 거의 같고 목록의 p99는 4,703 ms에서 22 ms가 됐다. 나중에 해시 위치와 동시 계산 제한을 나눠 쟀다. 해시를 밖으로 옮기는 것만으로 p99가 5,268 ms에서 325 ms가 됐고, 제한까지 더하면 23 ms다. 제한만 하면 4,522 ms다. CPU는 네 조건 모두 가득 찼고, 커넥션 대기는 해시가 트랜잭션 안에 있을 때만 이어졌다. 대신 한꺼번에 몰린 로그인 일부는 503을 받는다. 운영과 같은 사양의 서버에서 다시 재니 해시만 옮겨서는 5,911 ms가 2,502 ms가 됐고, 제한까지 더해야 60 ms였다. 남은 2.5초는 요청 스레드 상한을 올리니 0.72초가 됐다. 그래도 남는 시간은 해시끼리 CPU를 다툰 것으로 본다. ([기록][login], [나눠 잰 기록](perf/login-split.md), [같은 사양의 서버](perf/prod-spec.md))

**일 배치가 잠금과 무관한 공고 목록까지 멈췄다.** 배치가 공고를 잠근 동안 지원 요청이 기다렸다. 밀린 8,769건을 처리할 때 목록이 7초까지 멈췄다. 커넥션 풀을 30개로 늘리니 목록만 풀리고 지원은 그대로 기다렸다. 이 결과로 기다리는 지원 요청이 커넥션을 쥐고 있었다고 판단했다. 나중에 같은 시각의 값을 재서 확인했다. 지원 9건이 공고 잠금을 기다리며 커넥션을 쥐었고, 배치의 1개와 합쳐 풀 10개가 찼다. 나머지 지원 3건과 목록이 커넥션을 기다렸다. 풀은 늘리지 않고, 취소하지 않을 지원을 잠그기 전에 거르고 50건마다 커밋해 잠금을 짧게 쥐었다. 목록의 최대 대기는 33 ms가 됐다. 대신 이 변경으로 배치 시간은 7.3~7.7초에서 12.3~12.8초로 늘었다. 그 뒤 잠금과 쓰기를 묶은 지금 코드는 비슷한 물량(8,686건)을 1.5~2.0초에 처리한다. 운영과 같은 사양의 서버에서는 고치기 전의 목록이 30초를 기다리다 500으로 끝났다. 지금은 목록 최대 298 ms, 지원 최대 306 ms로 기준 200 ms를 넘고, 만료 step은 32~33초 걸린다. ([기록][expire], [순서를 잰 기록](perf/expire-wait.md), [같은 사양의 서버](perf/prod-spec.md))

**검색을 빠르게 하려던 인덱스가 흔한 검색어를 느리게 했다.** `LIKE`를 FULLTEXT(ngram) 인덱스로 바꾼 뒤 쟀다. 공고 10만 건에서 모든 공고에 든 낱말을 기본 검색으로 찾으면 목록과 건수 조회의 합이 60 ms에서 320 ms로 늘었다. `LIKE`는 최신순으로 20건을 찾으면 멈추지만 FULLTEXT는 맞는 공고를 모두 모아 정렬했다. 제목이나 설명에서만 드문 낱말을 찾을 때는 FULLTEXT가 빨랐지만, 기본 검색에서는 가장 느린 요청도 나아지지 않아 `LIKE`로 되돌렸다. ([기록][search])

**잠근 뒤 다시 읽었는데 옛 값이 나왔다.** 지원 취소가 공고 잠금을 기다리는 사이 그 지원이 수락되면 대기자가 자동으로 수락되지 않았다. 격리 수준은 READ COMMITTED라 DB는 새 값을 준다. 같은 트랜잭션에서 같은 조회를 두 번 불러 MyBatis 1차 캐시가 옛 값을 돌려준 것이었다. 캐시 범위를 문장 단위(`local-cache-scope: statement`)로 바꿨다.

[login]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/login-storm.md
[expire]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/expire-batch.md
[search]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/search-explain.md#다른-쿼리-형태와-10만-건-시드

## Invariants & Rejected Alternatives
지켜야 할 결정의 이유와 쓰지 않기로 한 대안이다. 수치는 따로 적지 않으면 로컬 컨테이너와 가상 머신에서 잰 값이다. 설정값 자체는 "설정값" 표에 있다.

### 서버 구성
- **backend는 한 대만 띄운다.** 실행 중 확인이 JVM 안의 `synchronized`라, 두 대면 실패한 배치의 재시작이 겹치고 새로 뜬 서버가 다른 서버의 실행을 FAILED로 바꾼다. 푸시 발송만 여러 대에서도 겹치지 않는다.
- **1 GiB 인스턴스는 쓰지 않는다.** `performance_schema`를 켠 채 상한 416 MB, 버퍼 풀 64 MB로 재니 MySQL이 메모리 부족으로 뜨지 않았다. 끈 구성은 재지 않았다. MySQL은 버퍼 풀 밖에서도 메모리를 쓰므로(버퍼 풀 128 MB로 부하를 준 최대에서, 켜면 약 460 MB, 끄면 약 240 MB. 서로 다른 환경의 값이다) 상한을 줄일 때 버퍼 풀만 보고 정하지 않는다.
- **2 GiB 서버에서 세 컨테이너 상한의 합은 1,368 MB다.** 요청이 없을 때 서버에 남은 메모리와 컨테이너가 쓰던 메모리를 더하면 약 1,369 MiB다. 합이 1,824 MB이던 때 이 크기로 묶고 과부하를 주면 backend가 종료됐다. 하나를 올리면 다른 하나를 내린다.
- **운영 MySQL은 `performance_schema`를 끈다(`deploy/mysql.cnf`).** 버퍼 풀 밖의 메모리를 줄이려는 것이다. 같은 환경에서 켜고 끈 것을 견준 측정은 일 배치가 돌지 않은 한 번씩뿐이다(버퍼 풀 256 MB에서 최대 622 MB와 376 MB). 대가로 문장별 통계와 `sys.innodb_lock_waits`를 쓸 수 없다. 잠금은 `information_schema.innodb_trx`로 본다([배포 문서](DEPLOY.md#db가-잠겨-느릴-때)).
- **운영 MySQL의 로그 버퍼는 16 MB, malloc 아레나는 2개다(`deploy/mysql.cnf`, `deploy/docker-compose.prod.yml`).** 기본값(64 MB, CPU 수의 8배)에서는 배치, 백업, 재시작을 되풀이할수록 메모리가 늘어 상한 410 MB에 가까워졌다. 부하를 더한 시험에서는 세 번 모두 MySQL이 디스크만 읽으며 멈췄다. 두 값을 함께 바꾸면 326 ~ 338 MB다([측정](perf/prod-spec.md#mysql-메모리)). 기각: 상한 올리기(backend에서 빼야 한다), 버퍼 풀 96 MB(386 MB까지 계속 늘었다). 대가로 스레드가 메모리를 받을 때 서로 기다릴 수 있다. 시험에서는 차이가 보이지 않았다.
- 기각: 운영의 버퍼 풀 256 MB. 데이터 350 MB에서 처리량과 응답 시간이 128 MB와 비슷했고 MySQL이 약 140 MB를 더 썼다.
- **최대 힙은 상한의 30%다.** 사진 디코딩과 파일 버퍼는 힙 밖의 메모리를 쓴다. 힙이 가득 찬 적도 있다. 9.9 MB JSON 10개를 한꺼번에 받으면 backend가 다시 떴다. 그 뒤 요청 크기를 제한했다. 40%에서는 연결 1,200개, 사진 올리기, 일 배치를 겹친 세 번 가운데 한 번 상한에 닿아 다시 떴다.
- **요청 스레드는 50개, `jdk.nio.maxCachedBufferSize`는 128 KB다.** JDK는 파일을 읽고 쓴 크기의 버퍼를 스레드마다 힙 밖에 남긴다. 기본값(200개, 제한 없음)은 사진 크기의 버퍼가 쌓여 강제 종료됐다.
- **`MALLOC_ARENA_MAX=2`와 `MALLOC_MMAP_THRESHOLD_=131072`를 지우지 않는다.** glibc가 사진을 풀 때 쓴 큰 메모리를 돌려주지 않고 쥐어 최대 사용량이 늘어난다.

### 엣지
- **backend로 가는 연결은 100개다.** 1,000개는 한계를 넘은 부하에서 성공한 요청의 p50이 약 1~2초로 늘었고(100개는 약 0.15초), 64개는 버틸 수 있는 초당 280건에서도 거절했다.
- **쉬는 연결은 nginx가 30초에 먼저 닫는다.** Tomcat(60초)이 먼저 닫으면 그 순간의 POST는 nginx가 다시 보내지 않아 503이 된다.
- **`upstream`의 `resolve`를 빼지 않는다.** 빼면 backend 컨테이너를 다시 만들어 IP가 바뀔 때 요청이 실패한다.
- **작업 프로세스마다 연결은 512개다.** 768개는 메모리 105 MB를 써서 응답 버퍼의 자리가 모자란다. 알려진 한계: IP 여러 개가 1,024개를 모두 채우면 멈출 때까지 새 접속이 안 된다.
- **IP마다 연결은 100개다.** TLS를 맺다가 멈춘 연결 2,000개면 메모리 128 MB가 차 작업 프로세스가 종료된다. 한 IP가 100개를 열고 응답을 읽지 않으면 1 MB API 응답이 42 MB, 미리 압축한 JS가 37 MB였다.
- **이용자의 쉬는 연결은 15초에 닫는다(`keepalive_timeout`).** 65초면 화면을 다 받은 이용자의 연결이 IP마다 100개인 자리를 쥔다. 한 IP에 2초마다 한 명씩 50명이 오면 20~23명만 화면을 모두 받았고, 15초면 50명 모두 받았다.
- **사진 요청이 몰리면 바로 거절하지 않고 90개까지 기다리게 한다.** IP마다 동시 요청 제한만 두면 한 IP에서 10명이 함께 목록을 열 때 썸네일 일부가 429였다. 제한을 60개로 올리면 IP 두 개로 backend의 자리 100개가 차서 다른 IP의 조회가 503이었다. 목록에 사진이 있던 때의 값이다. 지금 목록에는 사진이 없다.
- **송신 버퍼는 평문과 TLS 모두 64k다.** 기본값은 응답을 읽지 않는 연결이 쌓이면 메모리 부족으로 종료된다. TLS는 nginx 버퍼도 함께 줄였다. TLS를 128k로 두면 IP 4~5개가 100개씩 연 400~500개에서 종료되고, 64k는 600개까지 버틴다. 800개면 종료된다. 대가로 큰 응답이 느려진다. 5 MB 사진이 왕복 100 ms에서 3.5초에서 6.0초로 는다. JS는 거의 같다. 기각: `send_timeout 10s`와 `reset_timedout_connection`. 최대 메모리가 줄지 않고 128 kbit/s 회선에서 JS가 중간에 끊긴다. [측정](perf/nginx-unread.md)
- 기각: 프록시 임시 파일 끄기. 읽지 않은 응답이 backend 쪽 소켓에 쌓이고 느린 클라이언트가 backend 연결을 오래 쥔다.
- 기각: HTTP/2. 연결 하나로 여러 요청을 보내 IP마다 연결 100개 제한이 요청을 묶지 못한다. 공고 목록의 첫 화면(왕복 40 ms, 20 Mbit)은 약 1,050 ms에서 885 ms가 되고 랜딩은 그대로다. 목록에 사진이 있던 때의 값이다. `/assets/`에 IP마다 동시 요청 20개 제한을 두어도, 응답을 받을 창을 0으로 알린 연결 100개가 작업 프로세스를 종료시켰다. 거절한 429도 메모리에 남기 때문이다. 연결마다 요청을 8개로, 송신 버퍼를 64k로 줄이면 `/assets/` 제한을 IP마다 100개로 두었을 때 IP 세 개까지 버틴다. 이 제한 없이 잰 첫 화면은 세 번 중 두 번이 HTTP/1.1의 범위(1,004~1,156 ms) 안이었고 한 번은 1,948 ms였다.
- 기각: 요청마다 압축하는 응답의 gzip 수준 9. 공고 100건에서 크기는 9% 줄고 CPU는 2.3배 든다. 수준 5를 쓴다.
- **JS와 CSS는 이미지를 빌드할 때 압축해 둔다(`gzip_static`).** 요청마다 압축하면 응답이 끝날 때까지 메모리를 쥐어, 읽지 않는 연결 200개로 128 MB가 차 종료됐다. 미리 압축하면 69 MB다.
- **`/api/admin/`의 오류 로그 수준(`crit`)과 HTML의 `Referrer-Policy: strict-origin`은 함께 둔다.** nginx 오류 로그는 주소와 Referer를 그대로 적는다. 둘 중 하나만 있으면 backend가 멈췄을 때 관리자가 검색한 이름과 이메일이 남는다. 회원 검색을 POST로 바꾸는 안은 화면 주소가 Referer로 그대로 나가 기각했다.
- **전화번호, 현장 확인 코드, CSRF 토큰, 임시 비밀번호를 담는 응답은 압축하지 않는다.** 지원자 목록의 압축 크기로 전화번호가 맞는지 구분됐다(BREACH). 이런 응답을 더하면 압축하지 않는 경로에도 더한다.

### 커넥션과 트랜잭션
- **오래 걸리는 계산은 트랜잭션 밖에서 한다.** 비밀번호 해시, 썸네일, 엑셀 파일이 해당한다. 안에서 하면 계산하는 동안 커넥션을 쥔다. 로그인 50개가 이어질 때 무관한 공고 목록의 p99가 4.7초였고, 목록 약 1,200건 중 3건은 503이었다. 비밀번호 해시만 따로 재니 밖으로 옮기는 것만으로 p99가 5,268 ms에서 325 ms가 됐다. 운영과 같은 사양의 서버에서는 5,911 ms가 2,502 ms가 됐고, 동시 계산 제한까지 더해 60 ms가 됐다. ([기록](perf/login-split.md), [같은 사양의 서버](perf/prod-spec.md))
- **커넥션 대기(5초)는 잠금 대기(3초)보다 길게 둔다.** 잠금 대기의 기본값 50초에서는 배치가 잠긴 회원을 기다리는 동안 같은 묶음의 다른 회원 요청도 50초를 기다렸다.
- 기각: 커넥션 풀 30개. 공고 목록은 풀리지만 잠금을 기다리는 지원 요청은 그대로다. 만료 배치의 전 코드에서 풀을 30개로 늘리니 목록 최대는 42 ms 이하였고 지원은 7.2~7.6초를 기다렸다. 잠금 시간을 줄이는 쪽을 골랐다. 운영과 같은 사양의 서버에서도 목록 최대는 352 ms 이하였고 지원은 40.7~42.2초를 기다렸다. ([기록](perf/expire-wait.md), [같은 사양의 서버](perf/prod-spec.md))
- 기각: 지원의 응답 조회를 커밋 뒤로 옮기기. 한 공고에 지원 10건이 겹칠 때 중앙값이 42 ms에서 34 ms로 줄지만, 지금도 최대 54 ms다. 옮기면 커밋된 지원에 오류 응답이 나갈 수 있다.
- **autocommit, 격리 수준, 읽기 전용을 SQL로 바꾸지 않는다.** `useLocalSessionState=true`라 드라이버가 서버에 묻지 않고 기억한 값을 쓴다. 커밋을 생략할 수 있는 `useLocalTransactionState`는 켜지 않는다.
- **엑셀은 접근 기록을 커밋한 뒤 파일을 만든다.** 파일을 만들다 실패해도 기록은 남는다. 기록 저장이 실패하면 파일을 주지 않는다.
- **비밀번호 해시는 동시에 2개다.** 1개는 공고 목록이 빨라지지 않고 로그인만 절반으로 느려진다. 로그인은 계산 중인 2개와 기다리는 20개를 넘으면 503으로 거절한다. 거절이 목록을 빠르게 하는 것은 아니다. 기다리는 로그인이 요청 스레드 50개를 다 쓰지 않게 하려는 것이다. 기각: 스레드를 200개로 늘리고 모두 기다리게 하기. 목록은 같은 수준이지만 로그인이 몰린 만큼 대기가 길어진다. 기다리는 한도는 3초다. 2초면 운영과 같은 사양의 서버에서 자리를 얻은 로그인 일부가 끝까지 기다린 뒤 거절된다. 자리나 동시 계산 수를 바꾸면 한도도 다시 정한다. ([기록](perf/prod-spec.md#대기-자리-20개에-한도-2초는-짧았다))
- **해시의 자리는 로그인, 가입, 로그인한 회원·관리자 작업이 따로 쓴다.** 함께 쓰면 로그인이 자리 22개를 채운 동안 가입과 관리자 작업도 503을 받는다. 로그인 50개가 이어질 때 가입은 35건 중 4 ~ 8건, 관리자 작업은 35건 중 22 ~ 28건이 거절됐고, 나눈 뒤에는 0건이다(로컬). 동시에 계산하는 2개와 먼저 온 순서는 함께 쓴다. 자리는 로그인 22개, 가입 2개, 로그인한 회원·관리자 작업 2개다. 합 26개가 해시에 묶일 수 있는 요청 스레드의 상한이고 요청 스레드 50개에서 24개가 남는다. 모든 자리가 찼을 때 마지막 차례는 운영과 같은 사양의 처리량(초당 8.7건)으로 약 2.8초 뒤라 한도 3초 안이다. 대가: 성공한 로그인의 p50이 같은 회차끼리 12 ~ 79 ms 길다. 기각: 4개씩(마지막 차례가 3.2초로 한도를 넘는다), 종류마다 계산도 따로 묶기(동시에 6개를 계산해 CPU를 다툰다). ([기록](perf/login-split.md#자리를-종류별로-나누면-935))

### 배치와 잠금
- **배치는 작은 묶음마다 커밋한다.** 한 트랜잭션으로 돌리면 지원 요청이 공고 잠금을 기다리는 동안 무관한 공고 목록도 멈춘다. 기준은 사용자 요청의 최대 대기 200 ms다.
- **모집 마감은 공고 수가 아니라 처리할 행 200개로 끊는다.** 공고 50건씩은 지원이 몰리면 최대 599 ms를 기다리게 했다. 400행은 기준 안이지만 여유가 적고 600행은 기준을 넘는다.
- **응답 기한 취소는 50건씩이고 잠긴 공고와 지원은 건너뛴다(`SKIP LOCKED`).** 20건은 커밋이 2.5배이고 100건은 여유가 적다. 지원을 기다리다 3초를 넘기면 묶음이 롤백되고 뒤의 자동 출근까지 멈춘다. 건너뛴 지원은 사슬의 마지막 Step이 공고 하나씩 최대 3초 기다려 다시 처리한다. 그래도 잠긴 지원이 남으면 그 Step만 실패하고, 같은 새벽의 재실행이 이어서 취소한다. 기각: 끝에서 다시 `SKIP LOCKED`로 처리하기. 직전에 잠겨 있던 공고를 기다리지 않아 또 놓치기 쉽다. 만료 Step 안에서 다시 처리하고 성공으로 끝내기. 못 잠근 지원이 남아도 재실행되지 않아 하루 늦거나 만료 알림이 가지 않는다.
- **등급 산정은 500명씩이다.** 100명은 DB 왕복이 약 5배이고, 1,000명은 한 명이 잠겨 있을 때 더 느리다. 대가로 잠긴 회원이 있으면 같은 묶음의 회원 요청이 최대 3초 기다린다.
- **등급은 증분으로 산정하고 일요일이 지나면 전체를 다시 맞춘다.** 지난 실행을 믿을 수 없을 때도 전체를 산정한다. 실적은 잠금 없이 세고 등급이 바뀌는 회원만 잠근다.
- **증분 대상 조회의 `STRAIGHT_JOIN member`를 빼지 않는다.** 빼면 7일치 대상을 고를 때 읽는 행이 24,301개에서 115,883개로 는다.
- **자동 출근과 출근 예정 알림의 대상 조회는 공고 상태를 `OPEN`, `CLOSED`, `HIDDEN`으로 좁힌다.** 이 조건이 있어야 `(status, last_work_date)` 인덱스로 공고부터 읽는다. 없으면 자동 출근이 수락된 지원을 모두 읽어 공고 11만 6천 건에서 149 ms가 걸렸고, 있으면 30 ms다. `COMPLETED`와 `CANCELED` 공고에는 수락된 지원이 남지 않아 뺐다. 내린 공고에는 남을 수 있어 `HIDDEN`은 빼지 않는다. 기각: `STRAIGHT_JOIN`으로 순서 고정. 통계를 네 가지로 바꿔도 계획과 읽은 행이 같았다.
- 기각: 구인자 직전 취소를 저장하는 컬럼. 커버링 인덱스보다 약 20%만 빠르고 취소 경로마다 값을 채워야 한다.
- **여러 행을 id로 잠그거나 바꾸는 문장의 `FORCE INDEX (PRIMARY)`를 빼지 않는다.** 빼면 `IN` 목록이 표의 30~40%를 넘을 때 전체를 훑어 무관한 행의 잠금까지 기다린다. 히스토그램과 표본 확대로는 풀리지 않았다.
- **지원 취소는 근무를 id로 잠그고 id로 지운다.** 지원 번호로 잠그면 한 지원의 근무가 표의 대부분일 때 전체를 훑는다. 근무 행이 12개쯤인 부하에서 서로 다른 지원의 취소끼리 교착했다(36,000건에 449건). 바꾼 뒤에는 0건이다. 무관한 근무가 1,000행 있으면 바꾸기 전에도 나지 않았다.
- **id 목록을 수만 개로 늘리지 않는다.** 15만 행에서 id 4만 개를 넘기면 `FORCE INDEX (PRIMARY)`가 있어도 전체를 훑는다. 3만 개는 괜찮았다.
- **공고 취소·내리기는 `idx_job_application_job_post`로 지원을 잠근다.** 속도가 아니라 잠금 순서 때문이다. 상태가 든 인덱스로 읽으면 상태를 바꾸는 배치와 교착한다.
- **`idx_job_application_job_post`는 다른 인덱스와 앞 열이 겹쳐도 지우지 않는다.** 지우면 FK가 상태가 든 인덱스로 옮겨 가, 지원 취소가 공고를 잠그고 탈퇴와 수락이 교착한다. 다시 더해도 돌아오지 않고, 상태가 든 두 인덱스까지 다시 만들어야 한다.
- **알림은 500건씩 묶어 넣고 키가 충돌할 때만 기존 키를 찾는다.** 묶음마다 미리 찾는 안은 더 느려 기각했다.
- **`uk_notification_dedupe_key`는 내림차순으로 둔다.** 오름차순이면 NULL이 가장 작은 키 바로 앞에 놓인다. 그 키가 중복된 묶음이 커밋할 때까지 키 없는 알림의 저장이 기다리다 3초 뒤 실패했다.

### 조회와 인덱스
- **검색어는 `LIKE`로 찾는다.** 기각: FULLTEXT(ngram). 드문 낱말만 빠르고 흔한 낱말은 더 느리며, 1자는 찾지 못한다. 영문은 찾는 낱말도 있지만 `a`, `in` 같은 불용어가 든 토큰이 빠져 `LIKE`와 결과가 달라진다.
- **조건이 있는 검색은 정렬 순서로 20,000건까지만 살피고 커서로 잇는다.** 맞는 글이 적으면 OPEN 글을 끝까지 읽기 때문이다. 30,000건은 공고 100만 건의 일당순이 317 ms(20,000건은 230 ms)라 기각했다. 대가로 빈 쪽에 커서만 올 수 있다.
- **기준 위치가 있으면 살피는 범위를 두지 않고 위치 인덱스로 읽는다.** 20,000건 상한을 두면 반경 10 km에서 한 쪽도 채우지 못했다. 가까운 공고는 정렬 순서로 흩어져 있다.
- **날짜별 공고 수도 최신 OPEN 공고 20,000건에서 센다.** 하루 검색이 살피는 범위와 같아 두 건수가 맞는다. 모두 세면 OPEN 공고 10만 건에서 조건 없음이 149 ms, 비로그인 검색어가 332 ms였다. 범위를 두면 36 ms와 71 ms다. 대가로 OPEN 공고가 20,000건을 넘으면 오래된 공고는 수에 없다. 기각: 응답을 잠깐 보관하기. 첫 요청은 그대로 느리고 차단 관계 때문에 회원마다 따로 보관해야 한다.
- **비로그인 검색어가 빼는 번지는 생성 열로 저장하고, 한글로만 된 구인자 이름은 `LIKE`로 비교한다.** 공고마다 정규식과 `INSTR`를 돌리면 설명이 2,000자인 공고 20,000건에서 날짜별 공고 수가 1,043 ms였다. 바꾼 뒤 153 ms다. 대가로 정규식을 바꾸면 마이그레이션도 더해야 하고, 한글이 아닌 글자가 든 이름은 `INSTR`라 전처럼 느리다. 기각: 모든 이름을 `LIKE`로 비교하기. `straße`와 `strasse`처럼 드문 글자에서 검색 결과가 바뀐다. 이름이 있는지도 열로 저장하기. 회원 이름이 바뀔 때마다 그 회원의 공고를 다시 써야 한다. [측정](perf/anonymous-search.md)
- **기준 위치 없는 조건 검색은 정렬 인덱스로 고정한다.** 지역·일당 인덱스까지 넓히는 안은 기각했다. 두 인덱스는 살필 끝으로 범위를 좁히지 못해 상한을 넘겨 읽을 수 있다. 구직 글의 지역 인덱스는 `created_at`이 있어 후보에 둔다.
- **목록은 한 쪽의 글을 먼저 고른 뒤 코드 이름과 회원 통계를 붙인다.** 한 문장으로 조인하면 버릴 후보의 통계까지 세는 계획이 나온다.
- **관리자 목록은 `status` 조건이 없으면 `id`로 정렬한다.** 최신순 인덱스가 `status`로 시작해, 조건이 없으면 `created_at` 정렬이 표 전체를 읽는다. 첫 쪽에서 읽는 행이 신고 5만 건은 50,004에서 63, 공고 2만 6천 건은 28,143에서 2,202가 됐다. 기각: `created_at`만의 인덱스 더하기. 쓰기마다 고칠 인덱스가 늘고 순서는 `id`와 같다.
- 기각: 지역과 정렬 조합마다 인덱스 더하기. 공고 등록과 상태 변경마다 고칠 항목이 늘고, 줄어드는 정렬은 약 2 ms다.
- 기각: `job_application (applied_at)` 인덱스. 일별 통계 16.5 ms를 줄이지만, 한 공고에 지원이 2,000건쯤 몰리면 지원자 목록이 이 인덱스를 훑는다. 5,000건에서 3 ms가 95 ms가 됐다.
- 기각: 일별 통계 쿼리에 지원 상태를 모두 나열하기. 빠르지만 새 상태를 빠뜨리면 통계가 조용히 틀린다.
- **공고 목록의 평점은 한 쪽에서 구인자마다 한 번만 센다.** 평가가 1만 건인 구인자의 공고 20건이 한 쪽을 채우면 행마다 세어 97 ms였고, 한 번만 세고 인덱스에 `rating`을 담아 3 ms가 됐다.
- 기각: 회원 통계 테이블. 평가 작성과 완료 처리의 회원 잠금과 대조 배치가 생긴다. 평가 1만 건인 구인자도 3 ms다.
- 기각: 날짜가 지난 구직 글을 배치로 닫기. 최신순 인덱스에 `last_available_date`가 있어 표를 읽지 않고 거른다.
- **거리순 목록과 위치 조건 건수는 위치·지역 인덱스 가운데서 고르게 한다.** 위치만 강제하면 지역 하나나 좁은 일당 조건에서 느려진다. 일당 인덱스는 최소 일당 조건이 있을 때만 넣는다. 조건 없이 넣으면 OPEN 공고를 모두 읽는다.
- **조건이 없는 건수는 인덱스와 조인 순서를 고정한다.** 맡기면 회원 수와 통계에 따라 계획이 바뀐다. 조건이 있는 건수에 같은 인덱스를 강제하면 지역 건수가 4 ms에서 40 ms가 된다.

### 사진
- **동시에 처리하는 업로드는 전체 20건, 회원마다 2건이다.** 10건은 동시 20건에서도 거절하고, 50건은 썸네일 없이 저장되는 사진이 생기며 메모리를 약 450 MB 더 쓴다. 회원 상한이 없으면 한 명이 전체를 채운다.
- **썸네일은 동시에 2개까지 만들고 화소, 변, 스캔 수에 한도를 둔다.** 작은 파일도 디코딩에 메모리와 시간을 많이 쓰게 조작할 수 있다. 한도를 넘으면 썸네일 없이 원본을 보낸다.
- **썸네일은 브라우저가 5분 동안 다시 묻지 않는다.** 대가로 가려진 공고의 썸네일이 이미 본 사람에게 5분까지 남는다. 원본은 매번 권한을 확인한다.
- **`-XX:+ExitOnOutOfMemoryError`를 지우지 않는다.** 없으면 메모리 부족 뒤 서버가 떠 있는 채로 응답하지 않는다. 대가로 세션이 사라져 모든 회원이 다시 로그인한다.

### 푸시
- **함께 보내는 수는 8건이다.** 운영과 같은 사양의 서버에서 목록 초당 20건과 지원 초당 5건을 함께 주면, 17,000건의 95%가 8건씩은 약 4분 37초, 16건씩은 약 3분 38초에 나간다. 16건은 CPU를 97 ~ 98% 쓰고 목록의 p99가 135 ~ 139 ms다. 8건은 73 ~ 80 ms다. 4건은 46 ms이고 응답이 0.1초면 기준 10분도 지킨다. 그러나 응답을 0.15초로 늦추면 4건은 11분 28초로 기준을 넘기고 8건은 5분 57초다. ([기록](perf/prod-spec.md#오전-9시-푸시))
- **보내기 직전에 한 건씩 조건부 UPDATE로 가져간다.** 기각: `SKIP LOCKED`로 10건씩 가져가기. 약 10% 빠르지만 앞 건을 기다리는 시간이 재시도 간격 1분을 넘으면 다른 서버가 같은 행을 다시 가져간다.
- 기각: 비동기 발송. 지금 물량에는 필요 없고 종료와 연속 실패 처리가 복잡해진다. 한 번에 보낼 알림이 3만 건을 넘으면 먼저 볼 안이다.

## 한계와 다음 단계
- 백업은 하루 한 번이고 서버 밖으로 옮기는 일은 사람이 한다. 서버를 잃으면 마지막으로 옮긴 뒤의 데이터를 잃는다. 다음 단계는 객체 저장소로 자동 전송하는 것이다.
- 지표 수집이 없다. 알림은 서버 밖의 확인 서비스가 접속 실패와 일 배치·백업의 성공 신호 누락만 보낸다. 느린 요청은 nginx 접근 로그의 `request_time`으로 찾는다.
- IP마다 두는 제한은 통신사나 회사처럼 IP 하나를 함께 쓰는 이용자를 같이 막을 수 있다. 공격이 여러 IP에서 오면 막지 못한다. 트래픽이 늘면 CDN과 WAF를 앞에 둔다.
- 사진은 backend를 거쳐 서버의 디스크에 저장한다. 서버를 늘리면 브라우저가 객체 저장소에 직접 올리고 썸네일은 따로 만드는 구조로 바꾼다.
- 운영 서버에 이용자 요청을 섞은 부하를 준 측정이 없다. 운영 서버에서는 연결 수 제한, 디스크 fsync, 요청이 없을 때의 메모리를 쟀다. 실제 이용자의 기록도 없다.
- backend는 한 대만 띄울 수 있다. 배포하는 동안 요청을 받지 못하고, 다시 뜨면 모든 회원이 다시 로그인한다. 늘리기 전에 배치의 실행 중 확인, 세션, 사진 저장소를 먼저 바꿔야 한다. 비밀번호와 관리자 인증번호의 실패 횟수, IP별 하루 가입 수, 회원당 동시 업로드 수도 backend 메모리에서 세므로 서버마다 따로 센다. 이유는 [서버 구성](#서버-구성)에 있다.
- 검색어가 `LIKE`라 맞는 공고가 적으면 여러 번 이어서 찾아야 한다. 기준 위치 없이 조건을 넣은 검색은 한 요청에서 모집 중인 공고 20,000건까지만 살핀다. 이유는 [조회와 인덱스](#조회와-인덱스)에 있다.
- 관리자가 등급 기준값을 고치는 화면은 만들지 않았다([요구사항](REQUIREMENTS.md#회원-등급) GRD-05).
- 실제 브라우저의 푸시 수신과 기상청 수집은 운영에서 확인한 기록이 없다. 시연 수단과 함께 [#692](https://github.com/calmfrug/farmlink/issues/692)에서 정한다.
- 배포에 남은 일은 [#112](https://github.com/calmfrug/farmlink/issues/112)에 있다.
