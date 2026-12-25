# 배포

AWS EC2 한 대에 Docker Compose로 nginx, backend, MySQL을 띄운다. 도메인은 DuckDNS 무료 서브도메인, 인증서는 Let's Encrypt를 쓴다. 이미지는 GitHub Container Registry(GHCR)에서 받고 서버에서 빌드하지 않는다.

## 구성도
```mermaid
flowchart LR
    user[브라우저] -->|HTTPS 443| nginx
    user -->|HTTP 80| nginx
    ghcr[GHCR 이미지] -->|pull| ec2
    le[Let's Encrypt] -->|HTTP-01 확인| nginx
    subgraph ec2[EC2, Docker Compose]
        nginx[nginx<br/>TLS 종단, 정적 파일] -->|/api/| backend[backend<br/>Spring Boot 8080]
        backend --> mysql[(MySQL 8.4)]
        backend --> uploads[(사진 볼륨)]
        certbot[certbot<br/>호스트 cron] -->|인증서 복사, reload| nginx
    end
```

## 보안 그룹
| 포트 | 허용 | 용도 |
|---|---|---|
| 443 | 전체 | HTTPS. nginx 컨테이너 8443으로 간다 |
| 80 | 전체 | 인증서 발급 확인과 `/healthz`. 나머지는 HTTPS로 301. nginx 컨테이너 8080으로 간다 |
| 22 | 관리자 IP만 | SSH |

backend 8080은 서버의 `127.0.0.1`에만 열리고 MySQL은 호스트에 열지 않는다. 두 포트는 보안 그룹에도 넣지 않는다.

### IP마다 연결 100개
nginx는 TLS 연결마다 메모리를 쓴다. 요청이 없어도 쓴다. 한 IP가 연결을 많이 열면 다른 사람이 접속하지 못하므로 서버 방화벽에서 IP마다 100개로 묶는다. 80과 443을 함께 센다. 넘는 연결은 버리고, 앞의 연결이 끝나면 브라우저의 재시도가 들어온다. 고른 이유와 측정값은 [엣지 프록시](perf/edge-proxy.md)에 있다.

```bash
sudo install -m 0644 deploy/farmlink-connlimit.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable farmlink-connlimit
sudo systemctl restart farmlink-connlimit
sudo iptables -nvL FARMLINK-CONNLIMIT
```

마지막 명령에 `#conn src/32 > 100`이 보이면 들어간 것이다. 규칙은 Docker보다 먼저 들어가서 재부팅하거나 Docker를 다시 시작해도 남는다. 서비스 파일이 바뀐 버전을 배포할 때는 위 명령을 다시 실행한다.

- Docker가 공개한 포트는 `ufw`나 `INPUT` 규칙을 지나지 않는다. 그래서 Docker가 사용자 규칙용으로 두는 `DOCKER-USER`에서 전용 체인 `FARMLINK-CONNLIMIT`을 부른다.
- IPv4만 센다. 서버에 IPv6 주소를 붙이면 `ip6tables` 규칙도 넣어야 한다.
- 한 공인 IP를 함께 쓰는 회사나 통신사의 이용자는 100개를 나눠 쓴다. 브라우저 하나가 보통 6개까지 연다.

## 환경 변수
`deploy/prod.env.example`을 `deploy/prod.env`로 복사해 채운다. `prod.env`는 git에 올라가지 않는다.

| 이름 | 설명 | 비밀 |
|---|---|---|
| `APP_DOMAIN` | 접속 도메인. `<이름>.duckdns.org`. backend가 받는 유일한 Host다 | 아니오 |
| `IMAGE_TAG` | 배포할 커밋의 40자 git sha | 아니오 |
| `DB_NAME`, `DB_URL` | DB 이름과 JDBC 주소. 예시 값을 그대로 쓴다 | 아니오 |
| `DB_USERNAME`, `DB_PASSWORD` | 앱 전용 DB 계정. root를 쓰지 않는다 | 비밀번호만 예 |
| `MYSQL_ROOT_PASSWORD` | MySQL root 비밀번호 | 예 |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | 관리자가 없을 때 기동하면 만드는 관리자 계정. 관리자가 있으면 비워도 뜬다. 첫 로그인에서 비밀번호를 바꾼 뒤 `deploy/prod.env`에서 `ADMIN_PASSWORD` 값을 지운다 | 비밀번호만 예 |
| `PRIVACY_ENCRYPTION_KEYS` | 전화번호와 관리자 인증 앱 비밀값의 암호화 키. `1=<openssl rand -base64 32의 값>` | 예 |
| `PRIVACY_ACTIVE_KEY_VERSION` | 새로 암호화할 때 쓰는 키 버전. 처음은 `1` | 아니오 |
| `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `VAPID_SUBJECT` | 웹 푸시 키 쌍과 연락처(`mailto:` 주소). 비우면 푸시를 보내지 않는다 | 비밀 키만 예 |
| `KMA_SERVICE_KEY` | 기상청 단기예보 서비스 키. 비우면 예보를 받지 않는다 | 예 |
| `MYSQL_MEMORY`, `MYSQL_BUFFER_POOL_SIZE`, `BACKEND_MEMORY` | 컨테이너 메모리. 아래 표에서 고른다 | 아니오 |

쓰지 않는 선택 값은 `<입력>`을 지우고 비워 둔다. 값에 `$`가 있으면 작은따옴표로 감싼다. 감싸지 않으면 Compose가 변수로 읽는다.

| 인스턴스 메모리 | `MYSQL_MEMORY` | `MYSQL_BUFFER_POOL_SIZE` | `BACKEND_MEMORY` |
|---|---|---|---|
| 2 GiB | 800m | 256M | 896m |
| 4 GiB | 1600m | 1G | 1536m |

1 GiB에서는 MySQL이 뜨지 않는다. 잰 방법은 [운영 메모리](perf/prod-memory.md)에 있다.

**암호화 키를 잃으면 전화번호를 복구할 수 없다.** 키는 DB 백업과 다른 곳에 보관한다. 운영을 시작한 뒤에는 값을 덮어쓰지 않는다. 키를 바꿀 때는 `1=<기존>,2=<새 키>`로 더하고 활성 버전을 `2`로 올린다. 일 배치가 옛 값을 새 키로 바꾼다.

## 첫 배포
이미지는 `main`에 머지할 때 CI의 `images` job이 40자 git sha 태그로 GHCR에 올린다. 배포할 커밋의 이 job이 성공했는지 먼저 확인한다. 이미지는 x86_64용이라 ARM 인스턴스(t4g 등)에서는 뜨지 않는다. 처음 올라간 패키지가 private이면 GitHub의 패키지 설정에서 `farmlink-backend`와 `farmlink-frontend`를 public으로 바꾼다.

서버에 Docker와 Compose 플러그인, certbot을 설치하고 저장소를 받는다. 아래 명령은 저장소 루트에서 실행한다.

1. `deploy/prod.env`를 만들고 채운다. `chmod 600 deploy/prod.env`로 다른 사용자가 읽지 못하게 한다.
2. DuckDNS 서브도메인이 서버의 공인 IP를 가리키는지 확인한다.
3. 인증서를 발급한다. 인증서가 없으면 nginx가 뜨지 않으므로 Compose보다 먼저 한다. certbot이 80 포트를 직접 쓴다.
   ```bash
   sudo certbot certonly --standalone -d <APP_DOMAIN> \
     --deploy-hook "$PWD/deploy/certbot-deploy-hook.sh"
   ```
4. 인증서 확인 파일을 둘 폴더를 만든다: `mkdir -p deploy/acme`
5. "IP마다 연결 100개"의 명령으로 방화벽 규칙을 넣는다.
6. 이미지를 받고 띄운다.
   ```bash
   dc() { docker compose --env-file deploy/prod.env -f docker-compose.yml -f deploy/docker-compose.prod.yml "$@"; }
   dc pull
   dc up -d --no-build --wait
   ```

`dc`는 긴 명령을 줄인 셸 함수다. 새 터미널을 열면 다시 정의한다. 아래 절도 이 함수를 쓴다.

## 새 버전 배포
1. `deploy/prod.env`의 `IMAGE_TAG`를 배포할 커밋의 40자 git sha로 바꾼다.
2. `git fetch && git checkout <같은 sha>`로 Compose와 nginx 설정도 맞춘다.
3. `dc pull`과 `dc up -d --no-build --wait`를 차례로 실행한다.

nginx 설정만 바뀌면 컨테이너가 다시 만들어지지 않는다. 이때는 `dc up -d --no-build --force-recreate nginx`를 실행한다.

backend는 늘 하나만 띄운다. `up -d`는 옛 컨테이너를 멈춘 뒤 새 컨테이너를 띄운다. 두 개가 같은 DB를 쓰면 새 컨테이너가 옛 컨테이너의 일 배치를 실패로 바꾼다. 그래서 `--scale`이나 무중단 배포를 쓰지 않는다. 그동안 `/api/` 요청은 잠깐 503을 받는다.

backend의 종료 유예는 40초다(`stop_grace_period`). 응답하지 않는 푸시 서비스에 한 알림을 구독 5개로 보내던 중 멈추면 끝나는 데 25초가 걸렸다. Docker 기본값 10초에서는 결과를 쓰기 전에 강제 종료됐다.

이전 버전으로 되돌릴 때도 순서가 같다. DB 스키마는 되돌아가지 않으므로 배포 전에 백업한다.

## 인증서 갱신
갱신은 webroot 방식이다. 80 포트를 쓰는 nginx가 `deploy/acme/`의 확인 파일을 준다. 서버를 멈추지 않는다.

certbot을 패키지로 설치하면 자동 갱신 타이머가 함께 켜질 수 있다. 첫 발급이 standalone이라 이 타이머는 80 포트를 열려다 실패한다. `sudo systemctl disable --now certbot.timer`로 끈다.

root의 crontab에 넣는다(`sudo crontab -e`). cron은 경로가 짧으므로 certbot은 `command -v certbot`이 준 절대경로로 적는다.

```cron
17 4 * * * /usr/bin/certbot renew --quiet --webroot -w <저장소 절대경로>/deploy/acme
```

등록한 뒤 `sudo certbot renew --dry-run --webroot -w "$PWD/deploy/acme"`로 확인한다.

발급하거나 갱신하면 certbot이 `deploy/certbot-deploy-hook.sh`를 부른다.
- `fullchain.pem`과 `privkey.pem`을 `deploy/certs/`에 복사한다.
- 그룹을 101(nginx 컨테이너의 그룹), 권한을 0640으로 맞춘다.
- nginx가 떠 있으면 다시 읽게 한다. 떠 있지 않으면 복사만 한다.

## 확인
| 확인 | 기대 |
|---|---|
| `curl -I http://<APP_DOMAIN>/jobs` | 301, `Location: https://<APP_DOMAIN>/jobs` |
| `curl https://<APP_DOMAIN>/healthz` | 200 |
| `curl -i https://<APP_DOMAIN>/api/auth/csrf` | 200, `XSRF-TOKEN` 쿠키에 `Secure` |
| 관리자 로그인 | 성공. 세션 쿠키에 `Secure`, `HttpOnly`. 첫 로그인은 비밀번호 변경 화면으로 간다. 바꾼 뒤 인증 앱 등록 화면으로 간다. 등록한 뒤에는 로그인할 때 인증번호도 넣는다. `ADMIN_PASSWORD`를 지우고 `dc up -d --no-build --wait`로 다시 띄워도 뜬다 |
| 공고 등록 → 지원 → 수락 | 일반회원 두 명으로 끝까지 된다 |
| `free -m`, `docker stats --no-stream` | 메모리가 남고 다시 시작한 컨테이너가 없다 |

## 관리자 인증 앱 분실
관리자는 로그인할 때 인증 앱(TOTP)의 6자리 번호도 넣는다. 인증 앱을 잃어버리면 서버에서 그 관리자의 등록을 지운다. 웹 화면에는 등록을 지우는 기능이 없다. 이메일 자리에 그 관리자의 이메일을 넣는다.

```bash
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"' <<'SQL'
UPDATE member
SET otp_secret = NULL, otp_pending_secret = NULL, otp_last_step = NULL,
    credential_version = credential_version + 1, updated_at = NOW()
WHERE email = 'admin@example.com' AND member_type = 'ADMIN';
SELECT ROW_COUNT();
SQL
```

마지막 줄이 1이면 지운 것이다. 0이면 이메일이 틀렸거나 관리자가 아니다. 그 관리자의 기존 로그인은 모두 끝난다. 다음 로그인은 인증번호 없이 되고, 바로 새 인증 앱을 등록하는 화면으로 간다.

등록하지 않은 관리자는 비밀번호만으로 로그인해 등록할 수 있다. 비밀번호가 샜을 수 있으면 위 SQL을 돌린 직후 그 관리자가 바로 로그인해 등록을 마치고, 이어서 비밀번호를 바꾼다. 등록 화면에서는 비밀번호를 바꿀 수 없다. 등록이 계속 실패하거나 모르는 등록이 생겼으면 누군가 먼저 등록하고 있는 것이다. 그때는 서버를 바깥에서 막은 뒤(방화벽 등) 같은 순서를 밟는다.

## 400으로 실패한 푸시 다시 보내기
푸시 서비스가 400을 주면 그 알림은 다시 보내지 않고 바로 실패로 끝난다. 푸시 요청을 만드는 코드가 틀린 버전을 배포하면 그동안의 푸시가 모두 이렇게 실패한다. 관리자 화면은 한 건씩만 다시 보낸다. 여러 건이면 고친 버전을 배포한 뒤 서버에서 아래 SQL을 돌린다.

시각 두 곳에는 잘못된 버전을 배포한 시각(KST)을 넣는다. 하루가 지난 알림은 때가 지났으니 시각은 24시간 안으로 잡는다. 더 오래됐으면 24시간 전 시각을 넣는다. 먼저 건수를 본다.

```bash
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"' <<'SQL'
SELECT type, COUNT(*) FROM notification_outbox
WHERE status = 'FAILED' AND last_error = 'HTTP 400' AND created_at >= '2026-12-25 09:00:00'
GROUP BY type;
SQL
```

건수가 맞으면 다시 보낸다.

```bash
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"' <<'SQL'
UPDATE notification_outbox
SET status = 'PENDING', attempt_count = 0, last_error = NULL, next_attempt_at = NOW()
WHERE status = 'FAILED' AND last_error = 'HTTP 400' AND created_at >= '2026-12-25 09:00:00';
SELECT ROW_COUNT();
SQL
```

30초 안에 발송기가 다시 보내기 시작한다. 결과는 관리자 화면의 외부 알림 발송 현황에서 본다. 다시 `HTTP 400`이 나오면 배포한 버전이 고쳐지지 않은 것이다.

## 암호화 키 교체
1. `deploy/prod.env`의 `PRIVACY_ENCRYPTION_KEYS`에 새 키를 쉼표로 더하고(`1=...,2=...`) `PRIVACY_ACTIVE_KEY_VERSION`을 새 버전으로 바꾼 뒤 `dc up -d --no-build --wait`로 다시 띄운다.
2. 일 배치가 전화번호를 새 키로 옮긴다. 관리자 인증 앱의 비밀값은 그 관리자가 다음에 로그인할 때 옮겨진다.
3. 아래 세 수가 모두 0이면 옛 키를 목록에서 뺀다. `v2:`는 새 버전이다. 0이 아닌 채 빼면 그 전화번호를 읽지 못하고 그 관리자가 로그인하지 못한다. 세 번째 수가 줄지 않으면 오래 로그인하지 않은 관리자다. 로그인하게 하거나 "관리자 인증 앱 분실"의 SQL로 등록을 지운다.

```bash
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"' <<'SQL'
SELECT COUNT(*) FROM member WHERE phone NOT LIKE 'v2:%';
SELECT COUNT(*) FROM member_history
WHERE JSON_VALUE(changes, '$.phone.before') NOT LIKE 'v2:%'
   OR JSON_VALUE(changes, '$.phone.after') NOT LIKE 'v2:%';
SELECT COUNT(*) FROM member WHERE otp_secret NOT LIKE 'v2:%';
SQL
```

옛 키를 뺄 때 인증 앱을 등록하던 관리자는 확인이 500으로 실패한다. 등록 화면을 새로 열면 새 키로 다시 시작한다.

## 백업과 복구
DB와 사진은 서버 한 대의 Docker 볼륨에만 있다. 볼륨을 잃으면 백업으로만 되살릴 수 있다. 백업에는 이름과 이메일이 들어 있으므로 저장소에 올리지 않고 접근을 제한한다. 암호화 키는 백업에 넣지 않는다.

### 백업
DB와 사진의 시점을 맞추려고 backend를 멈춘다. 그동안 `/api/`는 503이다.

```bash
(
set -o pipefail
umask 077
mkdir -p ~/farmlink-backup
dc stop backend
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot --single-transaction --no-tablespaces --set-gtid-purged=OFF "$MYSQL_DATABASE"' \
  | gzip > ~/farmlink-backup/db.sql.gz
dc run --rm --no-deps -T --entrypoint tar backend czf - -C /data/uploads . > ~/farmlink-backup/uploads.tar.gz
dc up -d --no-build --wait
)
```

괄호는 `umask`가 지금 셸에 남지 않게 한다. 괄호를 빼면 뒤에 만드는 폴더를 nginx가 읽지 못할 수 있다. 두 파일을 서버 밖으로 옮긴다. 다음 백업은 같은 이름의 파일을 덮어쓴다.

### 복구
빈 환경에서 한다. **이미 데이터가 있는 볼륨에 실행하면 그 데이터를 덮어쓴다.** `deploy/prod.env`에는 백업할 때 쓰던 암호화 키와 `IMAGE_TAG`를 넣는다. 새 서버면 "첫 배포"의 1~5단계를 먼저 끝낸다.

```bash
set -o pipefail
dc pull
dc up -d --no-build --wait mysql
gunzip -c ~/farmlink-backup/db.sql.gz \
  | dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"'
dc run --rm --no-deps -T --entrypoint tar backend xzf - -C /data/uploads < ~/farmlink-backup/uploads.tar.gz
dc up -d --no-build --wait
```

로컬의 빈 환경에 이 순서로 되살려 표의 행 수, 사진 파일, 관리자 로그인을 확인했다(2026-12-24).

## 비용과 자원 정리
만들기 전에 AWS 요금 계산기로 인스턴스, 디스크, 공인 IPv4의 월 비용을 확인하고 예산 알림을 건다. 상시 가동하지 않는다. 인스턴스를 중지해도 디스크와 고정 IP 요금은 계속 나간다.

정리 순서
1. 남길 데이터를 백업해 서버 밖으로 옮긴다.
2. 인스턴스를 종료(terminate)한다.
3. 디스크(EBS 볼륨)와 스냅샷이 지워졌는지 확인한다.
4. 고정 IP를 해제한다.
5. DuckDNS 레코드를 지운다.
6. 다음 청구서에서 남은 요금이 없는지 확인한다.

## 실패할 때
| 증상 | 확인할 것 |
|---|---|
| Compose가 `APP_DOMAIN is required`로 멈춘다 | `--env-file deploy/prod.env`를 썼는지, 값이 비지 않았는지 |
| 이미지를 받지 못한다 | `IMAGE_TAG`가 40자 sha인지, 그 커밋의 이미지가 GHCR에 있는지, 패키지가 public인지. 그 커밋의 CI가 실패했으면 이미지가 없다 |
| nginx가 되풀이해 다시 뜬다 | `dc logs nginx`. `deploy/certs/`에 두 파일이 있고 그룹이 101인지 |
| backend가 healthy가 되지 않는다 | `dc logs backend`. 암호화 키, `DB_URL` 중 빈 값이 있는지. 관리자가 아직 없는 DB면 `ADMIN_EMAIL`, `ADMIN_PASSWORD`도 |
| 모든 API가 400이다 | 접속 주소가 `APP_DOMAIN`과 같은지. IP로 접속하면 400이다 |
| 컨테이너가 종료 코드 137로 끝난다 | 메모리가 모자랐다. 인스턴스 크기와 메모리 값을 표와 맞춘다 |
| 한 곳에서 여러 명이 쓸 때만 접속이 느리거나 안 된다 | `sudo iptables -nvL FARMLINK-CONNLIMIT`의 `pkts`가 느는지. 늘면 그 IP가 연결 100개를 넘었다 |
| 인증서 발급이 실패한다 | DuckDNS가 서버 IP를 가리키는지, 80 포트가 열렸는지 |
| MySQL 비밀번호를 바꿨는데 접속이 안 된다 | 비밀번호는 볼륨을 처음 만들 때만 적용된다. DB 안에서 바꾼다 |
