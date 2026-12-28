---
name: 구현 단계 (step)
about: phases/mvp/stepNN-*.md 하나에 대응하는 작업 이슈
title: "[SNN] 제목"
labels: step
---
<!--
보통은 .claude/scripts/setup_github.py가 phases/mvp/stepNN-slug.md로 이슈를 만들고 갱신한다.
손으로 만들 때는 아래 형식에 step 파일 본문을 붙여 넣는다 (frontmatter 제외).
frontmatter 형식:
  step: N
  slug: 영문-slug
  title: "[SNN] 제목"          (NN은 step 번호 두 자리)
  milestone: "N주차"
  labels: [step, backend|frontend|infra, week-N]   (필요하면 security, blocked-human)
  requirements: [AAA-NN]       (없으면 [])
  depends_on: [step 번호]      (없으면 [])
마지막 줄 "의존:"에는 step 번호가 아니라 이슈 번호를 쓴다 (예: 의존: #1, #2). 없으면 "의존: 없음".
-->
step 파일: phases/mvp/stepNN-slug.md

# Step NN: 제목

## 목표

## 읽을 문서
-

## 작업
1.

## 테스트
- (요구사항 ID 또는 "ID 없음") Given , When , Then

## 포함하지 않음
-

## 완료 조건
```bash
.github/scripts/verify.sh
```

의존: 없음
