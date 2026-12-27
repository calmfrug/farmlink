# farmlink

일손이 필요한 농가와 일할 사람을 연결하는 농업 인력 중개 서비스다. 공고 모집부터 지원, 수락, 출근 확인, 정산, 평가까지 한 곳에서 처리한다. 한 계정으로 구인과 구직을 모두 한다.

## 핵심 기능
| 기능 | 내용 |
|---|---|
| 동시 수락 | 자리가 하나 남은 날짜에 여러 수락이 겹쳐도 한 건만 성공한다. 공고 행을 잠그고 날짜별 자리를 센다. 같은 날 두 곳에서 일하는 것은 유니크 제약이 막는다 |
| 상태 전이 | 공고, 지원, 근무, 정산의 상태를 정해진 순서로만 바꾼다. 표에 없는 전이는 409로 거절한다 |
| 일 배치 | 모집 마감, 자동 출근, 공고 완료, 등급 산정, 통계, 알림을 15단계로 처리한다. 같은 날짜로 다시 돌려도 결과가 중복되지 않는다 |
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
| 테스트 | JUnit 5, Testcontainers, ArchUnit, Vitest, Playwright |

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

## 문서
- [요구사항](public-docs/REQUIREMENTS.md)
- [아키텍처와 기각한 대안](public-docs/ARCHITECTURE.md)
- [ERD와 테이블 정의](public-docs/ERD.md)
- [API 명세](public-docs/API.md)
- [배포](public-docs/DEPLOY.md)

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
