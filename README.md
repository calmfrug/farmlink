<div align="center">
  <img src="frontend/public/icons/icon-192.png" width="72" alt="farmlink 로고">
  <h1>farmlink</h1>
  <p>일손이 필요한 농가와 일할 사람을 잇는 농촌 일자리 서비스</p>
  <img src="docs/screens/landing.png" width="820" alt="farmlink 첫 화면">
</div>

## 서비스 소개
공고 모집부터 지원, 수락, 출근 확인, 정산, 평가까지 한 곳에서 처리한다. 농촌에서는 같은 사람이 철마다 일손을 구하기도 하고 남의 일을 하러 가기도 한다. 그래서 한 계정으로 구인과 구직을 모두 한다.

## 주요 기능
<table>
  <tr>
    <td width="50%"><img src="docs/screens/job-list.png" alt="공고 검색 화면"></td>
    <td width="50%"><img src="docs/screens/job-detail.png" alt="지원 화면"></td>
  </tr>
  <tr>
    <td><b>공고 검색</b><br>날짜마다 일할 곳의 수를 보고 지역, 품목, 급여, 거리로 찾는다</td>
    <td><b>지원</b><br>일할 날을 골라 지원한다. 받을 금액을 바로 본다</td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screens/applicants.png" alt="지원자 관리 화면"></td>
    <td width="50%"><img src="docs/screens/seeker.png" alt="작업자 찾기 화면"></td>
  </tr>
  <tr>
    <td><b>지원자 관리</b><br>날짜별로 남은 자리를 보며 수락한다. 자리가 찬 날은 더 수락할 수 없다</td>
    <td><b>작업자 찾기</b><br>구직 글을 보고 먼저 일을 제안한다</td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screens/schedule.png" alt="내 지원 화면"></td>
    <td width="50%"><img src="docs/screens/settlement.png" alt="정산 화면"></td>
  </tr>
  <tr>
    <td><b>내 지원</b><br>지원 상태와 근무일을 확인하고 출근을 신고한다</td>
    <td><b>정산</b><br>일한 날만큼 정산 기록을 만들고 지급 여부를 남긴다</td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screens/admin-report.png" alt="신고 처리 화면"></td>
    <td width="50%"><img src="docs/screens/admin-stats.png" alt="관리자 대시보드 화면"></td>
  </tr>
  <tr>
    <td><b>신고 처리</b><br>관리자가 거래 이력을 보고 판정한다. 승인하면 두 회원이 서로 차단된다</td>
    <td><b>관리자 대시보드</b><br>처리할 일과 지역별 통계를 보고 엑셀로 받는다</td>
  </tr>
</table>

화면의 이름, 연락처, 공고, 통계는 모두 시험용 데이터다.

## 기술 스택
**백엔드**
<p>
  <img alt="Java 21" src="https://img.shields.io/badge/Java%2021-437291?style=flat-square&logo=openjdk&logoColor=white">
  <img alt="Spring Boot" src="https://img.shields.io/badge/Spring%20Boot-6DB33F?style=flat-square&logo=springboot&logoColor=white">
  <img alt="Spring Security" src="https://img.shields.io/badge/Spring%20Security-6DB33F?style=flat-square&logo=springsecurity&logoColor=white">
  <img alt="Spring Batch" src="https://img.shields.io/badge/Spring%20Batch-6DB33F?style=flat-square&logo=spring&logoColor=white">
  <img alt="MyBatis" src="https://img.shields.io/badge/MyBatis-333333?style=flat-square">
  <img alt="MySQL 8.4" src="https://img.shields.io/badge/MySQL%208.4-4479A1?style=flat-square&logo=mysql&logoColor=white">
  <img alt="Flyway" src="https://img.shields.io/badge/Flyway-CC0200?style=flat-square&logo=flyway&logoColor=white">
</p>

**프론트엔드**
<p>
  <img alt="React" src="https://img.shields.io/badge/React-20232A?style=flat-square&logo=react&logoColor=white">
  <img alt="TypeScript" src="https://img.shields.io/badge/TypeScript-3178C6?style=flat-square&logo=typescript&logoColor=white">
  <img alt="Vite" src="https://img.shields.io/badge/Vite-646CFF?style=flat-square&logo=vite&logoColor=white">
  <img alt="TanStack Query" src="https://img.shields.io/badge/TanStack%20Query-FF4154?style=flat-square&logo=reactquery&logoColor=white">
</p>

**인프라**
<p>
  <img alt="AWS EC2" src="https://img.shields.io/badge/AWS%20EC2-FF9900?style=flat-square">
  <img alt="Docker" src="https://img.shields.io/badge/Docker-2496ED?style=flat-square&logo=docker&logoColor=white">
  <img alt="nginx" src="https://img.shields.io/badge/nginx-009639?style=flat-square&logo=nginx&logoColor=white">
  <img alt="GitHub Actions" src="https://img.shields.io/badge/GitHub%20Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white">
</p>

**테스트**
<p>
  <img alt="JUnit" src="https://img.shields.io/badge/JUnit-25A162?style=flat-square&logo=junit5&logoColor=white">
  <img alt="Testcontainers" src="https://img.shields.io/badge/Testcontainers-291A3F?style=flat-square">
  <img alt="Vitest" src="https://img.shields.io/badge/Vitest-6E9F18?style=flat-square&logo=vitest&logoColor=white">
  <img alt="Playwright" src="https://img.shields.io/badge/Playwright-2EAD33?style=flat-square">
</p>

## 아키텍처
```mermaid
flowchart LR
    browser[브라우저] --> nginx
    subgraph ec2[AWS EC2, Docker Compose]
        nginx[nginx] -->|/api/| app[Spring Boot]
        app --> db[(MySQL)]
        app --> files[(사진)]
    end
    app --> push[웹 푸시]
    app --> kma[기상청 API]
    repo[GitHub Actions] -->|이미지| ghcr[GitHub Container Registry]
    ghcr --> ec2
```

## 문제 해결과 측정 기록
| 문제 | 결과 | PR | 측정 기록 |
|---|---|---|---|
| 로그인이 몰리면 상관없는 공고 목록까지 느려진다 | 로그인 50개가 이어질 때 목록 p99 6.4초 → 0.075초. 넘치는 로그인은 503으로 거절한다 | [#676](https://github.com/calmfrug/farmlink/pull/676), [#906](https://github.com/calmfrug/farmlink/pull/906) | [운영과 같은 사양](docs/perf/prod-spec.md), [원인별 몫](docs/perf/login-split.md) |
| 두 사람이 동시에 취소하면 교착으로 한쪽이 실패한다 | 600쌍 중 교착 600쌍 → 0쌍 | [#753](https://github.com/calmfrug/farmlink/pull/753), [#920](https://github.com/calmfrug/farmlink/pull/920) | [교착](docs/perf/backfill-deadlock.md) |
| 출근 분쟁이 쌓일수록 등급 배치가 느려진다 | 회원 5만 명, 분쟁 3,000건에서 약 2분 → 8~9초 | [#611](https://github.com/calmfrug/farmlink/pull/611) | [운영과 같은 사양](docs/perf/prod-spec.md), [등급 집계](docs/perf/grade-dispute.md) |
| 배치는 성공했는데 기한 지난 지원이 남는다 | 남은 지원 1~7건 → 0건 | [#901](https://github.com/calmfrug/farmlink/pull/901), [#933](https://github.com/calmfrug/farmlink/pull/933) | [만료 배치](docs/perf/expire-wait.md) |

모두 시험용 데이터로 재현한 값이다. 로그인과 등급은 운영과 같은 사양의 AWS 서버에서, 교착과 만료는 로컬에서 쟀다. 조건과 한계는 [측정 색인](docs/perf/README.md)에, 설계 이유와 버린 방법은 [ARCHITECTURE](docs/ARCHITECTURE.md)에 있다.

## 실행
Docker와 Java 21이 필요하다. 80과 8080 포트를 쓴다.

```bash
cp deploy/.env.example deploy/.env
(cd backend && ./gradlew bootJar)
docker compose -f deploy/docker-compose.yml up -d --build
```

`http://localhost`에서 `poster1@demo.local`(구인자)이나 `worker1@demo.local`(작업자)로 로그인한다. 비밀번호는 `deploy/.env`의 `DEMO_PASSWORD`다.

지원과 수락은 시연 공고로 바로 해 볼 수 있다. 새 공고를 등록하려면 위치를 정할 카카오 지도 키가 필요하다. 카카오 개발자 사이트에서 카카오맵 사용 설정을 켜고 JavaScript SDK 도메인에 `http://localhost`를 등록한다. JavaScript 키를 `KAKAO_MAP_KEY`에 넣고 마지막 명령을 다시 실행한다.
