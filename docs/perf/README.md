# 성능 측정 색인

잰 값을 한곳에 모았다. 모두 가상 데이터에서 잰 값이고 실제 이용자의 기록이 아니다. 로그인, 만료 배치, 등급, 푸시의 전후는 운영과 같은 사양의 AWS 서버에서도 쟀다. 나머지는 로컬에서 쟀다. 값을 읽기 전에 아래 "공통 조건"과 "한계"를 먼저 본다.

## 전후
| 무엇 | 조건 | 전 | 후 | 기록 |
|---|---|---|---|---|
| 로그인이 몰릴 때 공고 목록의 p99 | 이어지는 로그인 50개, 목록 초당 20건. MySQL과 backend가 CPU 2개를 나눠 쓴다. nginx를 거치지 않는다. 여러 변경을 함께 적용했고 몫은 [login-split](login-split.md)에서 나눠 쟀다 | 4,703 ms | 22 ms | [login-storm][login] |
| 로그인이 몰릴 때 거절된 가입 | 이어지는 로그인 50개, 목록 초당 20건, 가입 초당 1건(35건), 네 번. 해시의 자리를 로그인, 가입, 로그인한 회원·관리자 작업으로 나눴다 | 4~8건 | 0건 | [login-split](login-split.md#자리를-종류별로-나누면-935) |
| 로그인이 몰릴 때 거절된 관리자의 회원 등록과 임시 비밀번호 발급 | 위와 같은 부하에 관리자 작업 초당 1건(35건), 세 번 | 22~28건 | 0건 | [login-split](login-split.md#관리자-작업을-초당-1건-보내면) |
| 로그인이 몰릴 때 공고 목록의 p99, 운영과 같은 사양의 서버 | 이어지는 로그인 50개, 목록 초당 20건. 지금 코드에서 해시 위치와 동시 계산 제한만 바꿨다 | 5,956~6,525 ms | 71~87 ms | [prod-spec](prod-spec.md) |
| 일 배치 중 공고 목록의 최대 대기 | 응답 기한 취소 하루치 333건, 동시 지원자 12명. 취소하지 않을 지원을 거르는 변경과 50건씩 커밋을 함께 적용했다 | 749~860 ms | 14~17 ms | [expire-batch][expire] |
| 일 배치 중 공고 목록의 최대 대기 | 같은 조건, 밀린 물량 8,769건 | 7,058~7,344 ms | 20~33 ms | [expire-batch][expire] |
| 일 배치 중 공고 목록의 최대 대기, #894에서 다시 잰 값 | 밀린 물량 8,686건, 동시 지원자 12명. "후"에 그 뒤의 다른 변경도 들어 있다 | 6,182~6,675 ms | 12~30 ms | [expire-wait](expire-wait.md) |
| 일 배치 중 지원의 최대 대기 | 밀린 물량 8,648건, 동시 지원자 12명. 전과 번갈아 잰 네 번이고, 따로 잰 네 번에서는 최대 126 ms였다. "후"에 그 뒤의 다른 변경도 들어 있다 | 6,235~6,381 ms | 19~32 ms | [expire-wait](expire-wait.md) |
| 일 배치 중 공고 목록의 최대 대기, 운영과 같은 사양의 서버 | 밀린 물량 8,839건, 동시 지원자 12명. "후"에 그 뒤의 다른 변경도 들어 있다 | 30초 뒤 500 오류 | 213~298 ms | [prod-spec](prod-spec.md) |
| 일 배치 중 지원의 최대 대기, 운영과 같은 사양의 서버 | 위와 같다 | 36.5~37.8초 | 274~306 ms | [prod-spec](prod-spec.md) |
| 일 배치를 12번 되풀이할 때 MySQL의 최대 메모리, 운영과 같은 사양의 서버 | 상한 410 MB, 매번 약 8,740건 취소, 앱 재시작·로그인·백업을 함께 되풀이. 로그 버퍼와 malloc 아레나 설정만 바꿨다 | 392~393 MB, 계속 늘어남 | 326 MB, 40번 되풀이하면 337 MB | [prod-spec](prod-spec.md#mysql-메모리) |
| 등급 전체 산정 시간 | 회원 5만 명, 처리된 분쟁 3,000건. 지금 코드에서 분쟁 집계 SQL만 바꿔 쟀다 | 23,987~24,201 ms | 2,018~2,204 ms | [grade-dispute](grade-dispute.md) |
| 등급 전체 산정 시간, 운영과 같은 사양의 서버 | 위와 같다 | 118.3~120.6초 | 8.1~9.0초 | [prod-spec](prod-spec.md#등급-배치) |
| 만료 배치의 재처리 중에 앱을 끄고 다시 실행했을 때 남은 지원, 운영과 같은 사양의 서버 | 잠긴 공고 5개의 지원 10건, 세 번씩. 배치는 전후 모두 성공으로 끝난다 | 세 번 모두 10건 | 세 번 모두 0건 | [prod-spec](prod-spec.md#건너뛴-공고를-다시-처리하는-중에-앱이-꺼지면) |
| 응답 기한 취소가 밀려 모집 마감이 취소한 지원의 작업자가 받은 알림 | 지원 행을 잠가 응답 기한 취소를 두 번 막고 첫 작업일 날짜의 배치를 돌렸다. 세 번씩. 모집 마감이 취소한 지원마다 알림을 만들게 바꿨다 | 세 번 모두 0건 | 세 번 모두 1건 | [close-notice](close-notice.md#응답-기한-취소가-밀린-지원이-받는-알림) |
| 취소와 수락이 겹칠 때 빠진 자동 승계 | 일부러 겹치게 보내 둘 다 성공했고, 취소가 수락 전 상태를 먼저 읽은 시도. 캐시 범위만 바꿔 쟀다 | 831번 중 831번 | 838번 중 0번 | [backfill-stale-read](backfill-stale-read.md) |
| 서로의 공고를 기다리던 두 사람이 함께 취소할 때 교착이 난 쌍 | 200쌍씩 세 번 일부러 겹쳤다. 고치기 직전 코드에서 회원 잠금만 바꿔 쟀다 | 600쌍 중 600쌍 | 600쌍 중 0쌍 | [backfill-deadlock](backfill-deadlock.md) |
| 디스크가 밀린 동안 사진 등록이 공고를 쥔 시간 | 업로드 디스크를 초당 20 MB로 묶고 다른 쓰기로 밀리게 했다. 네 번을 합친 최대 | 12.9초 | 0.03초 | [expire-wait](expire-wait.md#디스크가-밀리면-911) |
| 등급 산정 시간 | 회원 5만 명, 하루에 실적이 바뀐 695명, 한 번 측정 | 3,339 ms | 135 ms | [grade-batch][grade] |
| 자동 출근 처리 시간 | 2,004건, 다른 요청 없음 | 6,975~7,323 ms | 448~451 ms | [batch-locked-writes][locked] |
| 공고 목록 한 쪽의 사진 20장 | 4032x4032 JPEG 원본, 썸네일은 긴 변 256px. 목록에 사진이 있던 때의 값이고 지금 목록에는 사진이 없다 | 55.7 MB | 0.18 MB | [job-list-thumbnail][thumb] |
| 오전 9시 푸시의 95%가 나간 시각 | 17,000건, 한 건에 100 ms인 가짜 채널 | 1,977초 | 267~268초 | [push-send][push] |
| 오전 9시 푸시의 95%가 나간 시각, 지금 코드로 다시 잰 값 | 17,000건, 한 건에 100 ms인 가짜 채널. 동시 발송 수만 1건과 8건으로 바꿨다 | 1,977초 | 261~262초 | [push-concurrency](push-concurrency.md) |
| 오전 9시 푸시의 95%가 나간 시각, 운영과 같은 사양의 서버 | 17,000건, 100 ms 뒤에 답하는 가짜 푸시 서버. 암호화와 HTTP는 실제다. 동시 발송 수만 1건과 8건으로 바꿨다 | 1,876초 | 252~253초 | [prod-spec](prod-spec.md#오전-9시-푸시) |
| 지원 취소 한 번의 중앙값 | 대기자 3,000명, 첫 대기자가 수락되는 경우. 서비스 호출만 재서 HTTP와 커밋 시간이 빠졌다 | 1,652.81 ms | 54.28 ms | [backfill](backfill.md) |
| 지원 취소 중 다른 요청이 대기자의 회원 행을 기다린 시간의 p99 | 대기자 3,000명, 첫 대기자가 수락되는 취소를 15초 동안 되풀이, 세 번. 잠그는 대기자의 회원이 3,000명에서 1명이 됐다 | 37.40~38.42 ms | 2.86~2.92 ms | [backfill](backfill.md#빈-날짜를-채울-앞쪽-대기자만-잠그기-934) |
| 자동 출근 대상 조회의 중앙값 | 공고 11만 6천 건. 조회 문장만 쟀다 | 148.72 ms | 29.65 ms | [attendance-targets](attendance-targets.md) |
| 관리자 신고 목록 100건의 중앙값 | 신고 1,122건. 서비스 호출만 재서 HTTP와 JSON 변환 시간이 빠졌다 | 8.86 ms | 1.29 ms | [report-list](report-list.md) |
| 비로그인 날짜별 공고 수의 중앙값 | 설명 약 2,000자, 살피는 공고 20,000건이 모두 검색어에 맞고 구인자 이름이 한글인 경우. 서비스 호출만 재서 HTTP와 JSON 변환 시간이 빠졌다 | 1,042.96 ms | 152.70 ms | [anonymous-search](anonymous-search.md) |
| 읽지 않는 연결 500개에서 nginx의 최대 메모리 | IP 5개가 100개씩, 상한 128 MB, 세 번. 전에는 세 번 모두 작업 프로세스가 종료됐다 | 128 MB | 90 MB | [nginx-unread](nginx-unread.md) |

나빠진 값도 있다.

- 로그인: 동시에 받는 22개를 넘으면 기다리지 않고 503을 받는다. 운영과 같은 사양의 서버에서는 30초에 성공한 로그인이 324건에서 252건으로 줄었다([prod-spec](prod-spec.md)). 해시의 자리를 종류별로 나눈 뒤에는 가입이 로그인과 같은 줄에 서서, 로그인이 몰린 동안 성공한 로그인의 p50이 같은 회차끼리 12~79 ms 길다([login-split](login-split.md#자리를-종류별로-나누면-935)).
- 일 배치: 커밋이 늘어 밀린 물량의 처리 시간이 7.3~7.7초에서 12.3~12.8초로 늘었다. 그 뒤 잠금과 쓰기를 묶어 줄였다. #894에서 다시 재니 8,686건에 1.5~2.0초다([expire-wait](expire-wait.md)). 운영과 같은 사양의 서버에서는 지원이 이어지는 동안 만료 step이 32~33초 걸리고, 지원과 목록의 최대가 기준 200 ms를 넘는다. 이 시험에서 MySQL이 메모리 부족으로 두 번 종료됐다. 원인을 나눠 재고 설정 두 가지를 바꿨다([prod-spec](prod-spec.md#mysql-메모리)).
- 사진: 업로드가 사진 한 장에 73~138 ms 길어졌다.
- 사진: 5 MB 원본을 받는 시간이 왕복 100 ms에서 3.46초에서 5.99초로 늘었다(송신 버퍼 64k).
- 등급: 일요일이 지난 실행은 전체를 다시 세므로 줄지 않는다(3,138 ms와 3,343 ms). 전체 산정이 빨라져 지금은 바뀐 회원만 산정한 날과의 차이가 로컬에서 2초가 안 된다([grade-dispute](grade-dispute.md)). 운영과 같은 사양의 서버에서는 6~7초다([prod-spec](prod-spec.md#등급-배치)).
- 푸시: 8건씩 보내는 4~5분 동안 운영과 같은 사양의 서버에서 목록의 p50이 13~14 ms에서 21~22 ms, 지원의 p50이 15~16 ms에서 27~28 ms로 는다([prod-spec](prod-spec.md#오전-9시-푸시)).
- 승계: 앞쪽 대기자만 잠그면서 미리 계산하는 조회가 늘었다. 앞의 절반을 건너뛰는 취소는 줄지 않고, 대기자 300명에서 중앙값이 9.69~9.77 ms에서 11.43~12.38 ms가 됐다([backfill](backfill.md#빈-날짜를-채울-앞쪽-대기자만-잠그기-934)).
- 모집 마감: 취소한 지원마다 알림을 같은 트랜잭션에서 넣으면서 공고를 쥐는 시간이 늘었다. 남은 지원이 1,000건인 공고에서 중앙값이 26.87 ms에서 57.86 ms, 3,000건에서 79.47 ms에서 152.72 ms다. 다른 요청 없이 로컬에서 쟀다([close-notice](close-notice.md#공고를-쥐는-시간)).
- 승계: 지원 취소의 조회가 한 번 늘었다. API 요청 934건에서는 4,195번이 4,214번이 됐다([backfill-stale-read](backfill-stale-read.md)).

## 공통 조건
- macOS arm64 10코어 한 대에서 MySQL 8.4 컨테이너, 앱, 부하 도구가 함께 돌았다. 조건이 다른 기록은 그 문서에 적었다. [prod-spec](prod-spec.md)만 AWS 서버에서 쟀다.
- 시드는 만든 데이터다. 크기는 표의 조건과 각 기록에 있다.
- 전과 후는 같은 시드로 쟀다. "전"은 그 변경 직전의 코드이고 첫 버전이 아니다. 그 뒤의 다른 변경은 "후"에 들어 있지 않다. 예외가 둘이다. [expire-wait](expire-wait.md)와 [prod-spec](prod-spec.md)의 만료 배치는 "후"에만 다른 변경이 들어 있다. [grade-dispute](grade-dispute.md), [backfill-stale-read](backfill-stale-read.md), [push-concurrency](push-concurrency.md), [prod-spec](prod-spec.md)의 로그인, 등급, 푸시는 지금 코드에서 그 부분만 예전 방식으로 바꿔 "전"을 쟀다.
- 서로 다른 행의 값을 더하거나 이어서 비교하지 않는다. 잰 날과 조건이 다르다.

## 한계
- 실제 운영 서버에 이용자 요청을 섞은 부하를 준 측정은 없다. 운영 서버에서는 연결 수 제한, 디스크 fsync, 요청이 없을 때의 메모리를 쟀다. 로그인, 만료 배치, 등급, 푸시, MySQL 메모리는 운영과 같은 사양의 서버를 따로 띄워 쟀다([prod-spec](prod-spec.md)). 나머지 값은 CPU가 달라 운영의 응답 시간과 처리량으로 읽을 수 없다.
- 실제 이용자의 트래픽이 없어 요청 비율, 검색어, 데이터 분포는 가정이다.
- 잰 커밋을 적지 않은 기록이 많다. 변경은 기록에 적힌 이슈 번호로 찾는다.
- 앱과 DB가 한 컴퓨터에 있어 네트워크 왕복이 거의 없다. 운영도 같은 구조다.
- 반복 횟수가 기록마다 다르다. 등급 산정의 하루치와 사진 전송량은 한 번 잰 값이다.

## 기록
저장소에 있는 기록은 열셋이다.

| 문서 | 내용 |
|---|---|
| [backfill](backfill.md) | 지원 취소의 자동 승계 |
| [backfill-stale-read](backfill-stale-read.md) | 취소와 수락이 겹칠 때 옛 값을 읽어 빠지던 승계 |
| [backfill-deadlock](backfill-deadlock.md) | 서로의 공고를 기다리던 두 사람이 함께 취소할 때의 교착과 회원 잠금 방법 비교 |
| [attendance-targets](attendance-targets.md) | 자동 출근과 출근 예정 알림의 대상 조회 |
| [report-list](report-list.md) | 신고 목록의 사유 이름 조회 |
| [anonymous-search](anonymous-search.md) | 비로그인 검색어 검색의 이름과 번지 비교 |
| [login-split](login-split.md) | 로그인이 몰릴 때 해시 위치와 동시 계산 제한의 몫, 커넥션 대기와 CPU, 요청 스레드 상한, 종류별로 나눈 해시의 자리, nginx를 거친 접속 |
| [expire-wait](expire-wait.md) | 만료 배치 중 행 잠금 대기, 커넥션 대기, 목록 지연의 순서 |
| [close-notice](close-notice.md) | 모집 마감이 취소한 지원의 알림, 공고를 쥐는 시간, 마감 중 강제 종료 |
| [prod-spec](prod-spec.md) | 운영과 같은 사양의 서버에서 다시 잰 로그인, 만료 배치, 등급, 푸시. 동시 계산 수, 로그인 대기 자리와 한도, 거절의 몫, 커밋 크기, 배치 강제 종료, MySQL 메모리 |
| [grade-dispute](grade-dispute.md) | 등급 배치의 분쟁 집계와 바뀐 회원만 산정 |
| [push-concurrency](push-concurrency.md) | 오전 9시 푸시의 동시 발송 수와 커넥션 대기 |
| [nginx-unread](nginx-unread.md) | 응답을 읽지 않는 연결과 nginx의 메모리 |

표의 나머지 기록은 결정의 이유를 [아키텍처](../ARCHITECTURE.md#invariants--rejected-alternatives)로 옮기면서 지웠다. 링크는 지우기 직전 커밋의 문서를 연다. 그 문서의 설정값은 지금과 다를 수 있다.

[login]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/login-storm.md
[expire]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/expire-batch.md
[grade]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/grade-batch.md
[locked]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/batch-locked-writes.md
[thumb]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/job-list-thumbnail.md
[push]: https://github.com/calmfrug/farmlink/blob/009f41fff88fe8ed86a57475fbd0d29b7cdf9c96/public-docs/perf/push-send.md
