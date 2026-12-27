# farmlink

일손이 필요한 농가와 일할 사람을 연결하는 농업 인력 중개 서비스다. 공고 모집부터 지원, 수락, 출근 확인, 정산, 평가까지 한 곳에서 처리한다. 한 계정으로 구인과 구직을 모두 한다. 농촌에서는 같은 사람이 철마다 일손을 구하기도 하고 남의 일을 하러 가기도 하기 때문이다.

## 한 일과 잰 값
| 한 일 | 전 | 후 |
|---|---|---|
| 비밀번호 해시를 DB 트랜잭션 밖에서 동시에 두 개까지만 계산했다. 로그인 50개가 이어질 때 공고 목록의 p99(CPU 2개) | 4,703 ms | 22 ms |
| 일 배치가 취소하지 않을 지원을 먼저 거르고 50건씩 커밋했다. 지원 333건을 취소하는 동안 12명이 지원할 때 공고 목록의 최대 대기 | 749~860 ms | 14~17 ms |
| 실적이 바뀐 회원만 등급을 다시 산정했다. 회원 5만 명 가운데 695명이 바뀐 하루치(한 번 측정) | 3,339 ms | 135 ms |
| 사진을 올릴 때 썸네일을 만들었다. 공고 목록 한 쪽의 사진 20장 | 55.7 MB | 0.18 MB |
| 대기자를 묶어 잠그고 읽었다. 대기자가 3,000명일 때 지원 취소의 중앙값(서비스 호출만, HTTP와 커밋 제외) | 1,653 ms | 54 ms |

로컬 컴퓨터 한 대(macOS arm64 10코어)와 가상 데이터에서 쟀다. 운영 서버에서 부하를 준 값은 없다. 행마다의 조건과 근거, 나빠진 값은 [성능 측정 색인](public-docs/perf/README.md)에 있다.

## 핵심 기능
| 기능 | 내용 |
|---|---|
| 동시 수락 | 자리가 하나 남은 날짜에 여러 수락이 겹쳐도 한 건만 성공한다. 공고 행을 잠근 뒤 날짜마다 수락 인원(`accepted_count`)을 모집 인원과 비교하고 늘린다. 같은 날 두 곳에서 일하는 것은 유니크 제약이 막는다 |
| 상태 전이 | 공고, 지원, 근무, 정산의 상태를 [정해진 순서](public-docs/REQUIREMENTS.md#4-상태-흐름)로만 바꾼다. 서비스가 행을 잠근 뒤 상태를 검사하고 맞지 않으면 409로 거절한다 |
| 일 배치 | 모집 마감, 자동 출근, 공고 완료, 등급 산정, 통계, 알림을 [15단계](public-docs/ARCHITECTURE.md#step)로 처리한다. 같은 날짜로 다시 돌려도 결과가 중복되지 않는다. 더 늦은 날짜의 등급을 산정한 뒤에 지난 날짜를 돌리면 등급 산정은 건너뛴다 |
| 신고·차단 | 관리자가 신고를 승인하면 두 회원 사이를 차단한다. 차단한 회원끼리는 지원과 제안을 할 수 없다 |
| 알림 | 서비스 안 알림과 웹 푸시를 보낸다. 날씨가 나쁘면 작업 전에 알린다 |
| 개인정보 | 전화번호를 암호화해 저장한다. 관리자가 개인정보를 보면 기록을 남긴다 |

## 기술 스택
| 영역 | 기술 |
|---|---|
| 백엔드 | Java 21, Spring Boot, Spring Security, Spring Batch, MyBatis, Flyway |
| 프론트 | React, TypeScript, Vite, TanStack Query |
| DB | MySQL 8.4 |
| 실행 | Docker Compose, nginx |
| 테스트 | JUnit 6, Testcontainers, ArchUnit, Vitest, Playwright |

MyBatis, 세션, 서버 한 대, Spring Batch를 고르고 Redis와 메시지 큐를 쓰지 않은 이유는 [기술 선택](public-docs/ARCHITECTURE.md#기술-선택)에 있다.

## 구성도
```mermaid
flowchart LR
    browser[브라우저] --> nginx[nginx<br/>정적 파일, 프록시]
    nginx -->|/api/| app[Spring Boot]
    app -->|MyBatis| db[(MySQL)]
    app --> files[(사진 볼륨)]
    app -->|Web Push| push[브라우저 푸시 서비스]
    app -->|단기예보| kma[기상청 API]
```

## 어려웠던 점
**로그인이 몰리면 상관없는 공고 목록이 느려졌다.** 처음에는 CPU가 모자란 것으로 봤다. 원인은 트랜잭션 안에서 비밀번호 해시를 계산하는 동안 쥔 DB 커넥션이었다. 커넥션 10개가 모두 묶여 목록이 기다렸다. 해시를 트랜잭션 밖에서 동시에 두 개까지만 계산하게 했다. 성공한 로그인은 초당 약 30건으로 전과 같고 목록의 p99는 22 ms가 됐다. 대신 한꺼번에 몰린 로그인 일부는 503을 받는다. ([기록][login])

**일 배치가 잠금과 무관한 공고 목록까지 멈췄다.** 배치가 공고를 잠근 동안 지원 요청이 커넥션을 쥔 채 기다렸다. 밀린 8,769건을 처리할 때 목록이 7초까지 멈췄다. 커넥션 풀을 30개로 늘리니 목록만 풀리고 지원은 그대로 기다렸다. 그래서 풀을 늘리지 않고, 취소하지 않을 지원을 잠그기 전에 거르고 50건마다 커밋해 잠금을 짧게 쥐었다. 목록의 최대 대기는 33 ms가 됐다. 대신 이 변경으로 배치 시간은 7.3~7.7초에서 12.3~12.8초로 늘었다. ([기록][expire])

**검색을 빠르게 하려던 인덱스가 흔한 검색어를 느리게 했다.** `LIKE`를 FULLTEXT(ngram) 인덱스로 바꾼 뒤 쟀다. 공고 10만 건에서 모든 공고에 든 낱말을 기본 검색으로 찾으면 목록과 건수 조회의 합이 60 ms에서 320 ms로 늘었다. `LIKE`는 최신순으로 20건을 찾으면 멈추지만 FULLTEXT는 맞는 공고를 모두 모아 정렬했다. 제목이나 설명에서만 드문 낱말을 찾을 때는 FULLTEXT가 빨랐지만, 기본 검색에서는 가장 느린 요청도 나아지지 않아 `LIKE`로 되돌렸다. ([기록][search])

**잠근 뒤 다시 읽었는데 옛 값이 나왔다.** 지원 취소가 공고 잠금을 기다리는 사이 그 지원이 수락되면 대기자가 자동으로 수락되지 않았다. 격리 수준은 READ COMMITTED라 DB는 새 값을 준다. 같은 트랜잭션에서 같은 조회를 두 번 불러 MyBatis 1차 캐시가 옛 값을 돌려준 것이었다. 캐시 범위를 문장 단위(`local-cache-scope: statement`)로 바꿨다.

[login]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/login-storm.md
[expire]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/expire-batch.md
[search]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/search-explain.md#다른-쿼리-형태와-10만-건-시드

## 로컬 실행
Docker와 Java 21이 필요하다. 80과 8080 포트를 쓴다.

```bash
cp .env.example .env
scripts/up.sh
```

`http://localhost`로 접속한다. 처음 뜰 때 시연 데이터를 넣는다. 비밀번호는 `.env`에 있다.

| 계정 | 이메일 | 비밀번호 |
|---|---|---|
| 관리자 | `ADMIN_EMAIL`의 값 | `ADMIN_PASSWORD`의 값 |
| 구인자 | `poster1@demo.local` | `DEMO_PASSWORD`의 값 |
| 작업자 | `worker1@demo.local` | `DEMO_PASSWORD`의 값 |

`docker compose down`으로 끈다. `-v`를 붙이면 데이터도 지운다.

## 테스트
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

### 실행
백엔드 테스트는 Testcontainers로 MySQL을 띄우므로 Docker가 필요하다. 프론트는 Node 22.22.2 이상이 필요하다.

```bash
(cd backend && ./gradlew test)
(cd frontend && npm ci && npm test -- --run)
python3 scripts/check_traceability.py
```

E2E는 시연 데이터가 없는 `e2e` 프로필의 빈 DB에서 돈다. **`down -v`는 로컬 DB를 지운다.**

```bash
docker compose down -v
SPRING_PROFILES_ACTIVE=e2e scripts/up.sh --wait
(cd e2e && npm ci && npx playwright install chromium && npm test)
```

## 한계와 다음 단계
- 운영 서버에서 부하를 준 측정이 없다. 실제 이용자의 기록도 없다.
- backend는 한 대만 띄울 수 있다. 배포하는 동안 요청을 받지 못하고, 다시 뜨면 모든 회원이 다시 로그인한다. 늘리기 전에 배치의 실행 중 확인, 세션, 사진 저장소를 먼저 바꿔야 한다. 이유는 [서버 구성](public-docs/ARCHITECTURE.md#서버-구성)에 있다.
- 검색어가 `LIKE`라 맞는 공고가 적으면 여러 번 이어서 찾아야 한다. 기준 위치 없이 조건을 넣은 검색은 한 요청에서 모집 중인 공고 20,000건까지만 살핀다. 이유는 [조회와 인덱스](public-docs/ARCHITECTURE.md#조회와-인덱스)에 있다.
- 관리자가 등급 기준값을 고치는 화면은 만들지 않았다([요구사항](public-docs/REQUIREMENTS.md#회원-등급) GRD-05).
- 실제 브라우저의 푸시 수신과 기상청 수집은 운영에서 확인한 기록이 없다. 시연 수단과 함께 [#692](https://github.com/calmfrug/farmlink/issues/692)에서 정한다.
- 배포에 남은 일은 [#112](https://github.com/calmfrug/farmlink/issues/112)에 있다.

## 문서
- [요구사항](public-docs/REQUIREMENTS.md)
- [아키텍처와 기각한 대안](public-docs/ARCHITECTURE.md)
- [ERD와 테이블 정의](public-docs/ERD.md)
- [API 명세](public-docs/API.md)
- [배포](public-docs/DEPLOY.md)
- [성능 측정 색인](public-docs/perf/README.md)

## 화면 기록
2026-12-27에 시연 데이터를 넣은 로컬 환경에서 찍었다. 이름, 연락처, 공고는 모두 시험용이다. 지도는 카카오 지도 키가 있어야 나와서 그림에 없다.

### 공고 검색
![공고 검색](public-docs/screens/job-list.png)

### 공고 상세
![공고 상세](public-docs/screens/job-detail.png)

### 지원자 목록과 수락
![지원자 목록과 수락](public-docs/screens/applicants.png)

### 구직 글과 일 제안
![구직 글과 일 제안](public-docs/screens/seeker.png)

### 출근 확인
![출근 확인](public-docs/screens/schedule.png)

### 정산
![정산](public-docs/screens/settlement.png)

### 관리자 신고 처리
![관리자 신고 처리](public-docs/screens/admin-report.png)

### 관리자 통계
![관리자 통계](public-docs/screens/admin-stats.png)

## 배포 확인 기록
`https://farmlink.duckdns.org`에 배포했다. 상시 가동하지 않으므로 접속되지 않을 수 있다.

| 항목 | 결과 |
|---|---|
| 배포일 | 2026-12-24 |
| 처음 배포한 커밋 | `4f1ed940c0af96704792c0bf026eea99219232ba`. 아래 항목을 이 커밋에서 확인했다 |
| 갱신한 커밋 | `4f7020ecc266298c662f242ff7c298a926c5871f`. 같은 날 올리고 HTTPS 이동, 관리자 로그인, 카카오 지도를 다시 확인했다 |
| 연결 제한과 압축을 확인한 커밋 | `a91ac8d4b85259c7d365d1ceece0d27dcb8b7967`. 같은 날 올리고 첫 화면, 공고 목록 API, IP마다 연결 100개 제한, 미리 압축한 JS를 확인했다 |
| 새 디자인을 올린 커밋 | `5cfaa7d8406dfe1bfbf9dedae6652a505ff9727e`. 2026-12-27에 올리고 HTTP의 HTTPS 이동, 첫 화면의 새 디자인, 공고 목록 API를 확인했다 |
| 서버 | AWS EC2 `t3a.small`(2 GiB), 서울 리전 |
| HTTPS 접속과 HTTP의 HTTPS 이동 | 성공. HTTP는 301 |
| 관리자 로그인 | 성공 |
| 구인·구직 흐름 | 가입, 공고 등록, 지원, 수락까지 성공 |
| 쿠키의 Secure 속성 | 세션과 `XSRF-TOKEN` 쿠키에 있음 |
| 인증서 갱신 시험 | `certbot renew --dry-run --webroot`가 성공. 명령은 [배포](public-docs/DEPLOY.md) 문서의 "인증서 갱신"에 있다 |
