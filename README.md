<div align="center">
  <img src="frontend/public/icons/icon-192.png" width="72" alt="farmlink 로고">
  <h1>farmlink</h1>
  <p>일손이 필요한 농가와 일할 사람을 잇는 농촌 일자리 서비스</p>
  <a href="https://farmlink.duckdns.org">farmlink.duckdns.org</a>
  <br><br>
  <img src="public-docs/screens/landing.png" width="820" alt="farmlink 첫 화면">
</div>

## 서비스 소개
공고 모집부터 지원, 수락, 출근 확인, 정산, 평가까지 한 곳에서 처리한다. 농촌에서는 같은 사람이 철마다 일손을 구하기도 하고 남의 일을 하러 가기도 한다. 그래서 한 계정으로 구인과 구직을 모두 한다.

서버를 항상 켜 두지 않아 접속되지 않을 수 있다.

## 주요 기능
<table>
  <tr>
    <td width="50%"><img src="public-docs/screens/job-list.png" alt="공고 검색 화면"></td>
    <td width="50%"><img src="public-docs/screens/job-detail.png" alt="지원 화면"></td>
  </tr>
  <tr>
    <td><b>공고 검색</b><br>날짜마다 일할 곳의 수를 보고 지역, 품목, 급여, 거리로 찾는다</td>
    <td><b>지원</b><br>일할 날을 골라 지원한다. 받을 금액을 바로 본다</td>
  </tr>
  <tr>
    <td width="50%"><img src="public-docs/screens/applicants.png" alt="지원자 관리 화면"></td>
    <td width="50%"><img src="public-docs/screens/seeker.png" alt="작업자 찾기 화면"></td>
  </tr>
  <tr>
    <td><b>지원자 관리</b><br>날짜별로 남은 자리를 보며 수락한다. 자리가 찬 날은 더 수락할 수 없다</td>
    <td><b>작업자 찾기</b><br>구직 글을 보고 먼저 일을 제안한다</td>
  </tr>
  <tr>
    <td width="50%"><img src="public-docs/screens/schedule.png" alt="내 지원 화면"></td>
    <td width="50%"><img src="public-docs/screens/settlement.png" alt="정산 화면"></td>
  </tr>
  <tr>
    <td><b>내 지원</b><br>지원 상태와 근무일을 확인하고 출근을 신고한다</td>
    <td><b>정산</b><br>일한 날만큼 정산 기록을 만들고 지급 여부를 남긴다</td>
  </tr>
  <tr>
    <td width="50%"><img src="public-docs/screens/admin-report.png" alt="신고 처리 화면"></td>
    <td width="50%"><img src="public-docs/screens/admin-stats.png" alt="관리자 대시보드 화면"></td>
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

## 실행
Docker와 Java 21이 필요하다. 80과 8080 포트를 쓴다.

```bash
cp .env.example .env
scripts/up.sh
```

`http://localhost`에서 `poster1@demo.local`(구인자)이나 `worker1@demo.local`(작업자)로 로그인한다. 비밀번호는 `.env`의 `DEMO_PASSWORD`다.

## 문서
[요구사항](public-docs/REQUIREMENTS.md) · [아키텍처와 기술 선택](public-docs/ARCHITECTURE.md) · [ERD](public-docs/ERD.md) · [API](public-docs/API.md) · [배포](public-docs/DEPLOY.md) · [성능 개선](public-docs/perf/README.md)

## 만든 사람
[calmfrug](https://github.com/calmfrug) (1인 개발)
