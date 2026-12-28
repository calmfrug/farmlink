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
        certbot[certbot<br/>호스트 systemd 타이머] -->|인증서 복사, reload| nginx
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
nginx는 TLS 연결마다 메모리를 쓴다. 요청이 없어도 쓴다. 한 IP가 연결을 많이 열면 다른 사람이 접속하지 못하므로 서버 방화벽에서 IP마다 100개로 묶는다. 80과 443을 함께 센다. 넘는 연결은 버리고, 앞의 연결이 끝나면 브라우저의 재시도가 들어온다. 고른 이유는 [아키텍처](ARCHITECTURE.md#엣지)에 있다.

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
- 한 공인 IP를 함께 쓰는 회사나 통신사의 이용자는 100개를 나눠 쓴다. 브라우저 하나가 보통 6개까지 열고, 쉬는 연결은 nginx가 15초에 닫는다.

## 환경 변수
`deploy/prod.env.example`을 `deploy/prod.env`로 복사해 채운다. `prod.env`는 git에 올라가지 않는다.

| 이름 | 설명 | 비밀 |
|---|---|---|
| `APP_DOMAIN` | 접속 도메인. `<이름>.duckdns.org`. backend가 받는 유일한 Host다 | 아니오 |
| `IMAGE_TAG` | 배포할 커밋의 40자 git sha | 아니오 |
| `DB_NAME`, `DB_URL` | DB 이름과 JDBC 주소. 예시 값을 그대로 쓴다 | 아니오 |
| `DB_USERNAME`, `DB_PASSWORD` | 앱 전용 DB 계정. 행을 읽고 쓰는 권한만 있다. root를 쓰지 않는다 | 비밀번호만 예 |
| `DB_MIGRATION_USERNAME`, `DB_MIGRATION_PASSWORD` | 스키마를 바꾸는 Flyway만 쓰는 DB 계정. `DB_USERNAME`과 다른 이름을 쓴다 | 비밀번호만 예 |
| `MYSQL_ROOT_PASSWORD` | MySQL root 비밀번호 | 예 |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | 관리자가 없을 때 기동하면 만드는 관리자 계정. 관리자가 있으면 비워도 뜬다. 첫 로그인에서 비밀번호를 바꾼 뒤 `deploy/prod.env`에서 `ADMIN_PASSWORD` 값을 지운다 | 비밀번호만 예 |
| `PRIVACY_ENCRYPTION_KEYS` | 전화번호와 관리자 인증 앱 비밀값의 암호화 키. `1=<openssl rand -base64 32의 값>` | 예 |
| `PRIVACY_ACTIVE_KEY_VERSION` | 새로 암호화할 때 쓰는 키 버전. 처음은 `1` | 아니오 |
| `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `VAPID_SUBJECT` | 웹 푸시 키 쌍과 연락처(`mailto:` 주소). 비우면 푸시를 보내지 않는다 | 비밀 키만 예 |
| `KMA_SERVICE_KEY` | 기상청 단기예보 서비스 키. 비우면 예보를 받지 않는다 | 예 |
| `DAILY_BATCH_PING_URL`, `BACKUP_PING_URL` | 일 배치와 자동 백업이 성공할 때 부를 주소. 비우면 부르지 않는다. "일 배치와 백업의 실패 알림"에서 만든다 | 예 |
| `MYSQL_MEMORY`, `MYSQL_BUFFER_POOL_SIZE`, `BACKEND_MEMORY` | 컨테이너 메모리. 아래 표에서 고른다 | 아니오 |

쓰지 않는 선택 값은 `<입력>`을 지우고 비워 둔다. 값에 `$`가 있으면 작은따옴표로 감싼다. 감싸지 않으면 Compose가 변수로 읽는다.

| 인스턴스 메모리 | `MYSQL_MEMORY` | `MYSQL_BUFFER_POOL_SIZE` | `BACKEND_MEMORY` |
|---|---|---|---|
| 2 GiB | 410m | 128M | 830m |
| 4 GiB | 1600m | 1G | 1536m |

1 GiB는 쓰지 않는다. `performance_schema`를 켠 구성에서 MySQL이 뜨지 않았고, 끈 구성은 재지 않았다. 자세한 값은 [아키텍처](ARCHITECTURE.md#서버-구성)에 있다.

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
   dc() { docker compose --env-file deploy/prod.env -f deploy/docker-compose.yml -f deploy/docker-compose.prod.yml "$@"; }
   dc pull
   dc up -d --no-build --wait
   ```

`dc`는 긴 명령을 줄인 셸 함수다. 새 터미널을 열면 다시 정의한다. 아래 절도 이 함수를 쓴다.

## 새 버전 배포
1. `deploy/backup.sh`로 백업한다. 실패하면 배포하지 않는다. 서버의 저장소가 이 스크립트가 없는 버전이면 3단계를 먼저 하고, `IMAGE_TAG`는 옛 값인 채로 백업한 뒤 2단계로 간다.
2. `deploy/prod.env`의 `IMAGE_TAG`를 배포할 커밋의 40자 git sha로 바꾼다.
3. `git fetch && git checkout <같은 sha>`로 Compose와 nginx 설정도 맞춘다.
4. backend와 nginx만 받아 띄운다. 앱을 배포하면서 MySQL이 함께 다시 만들어지지 않게 `--no-deps`를 붙인다.
   ```bash
   dc pull backend nginx
   dc up -d --no-build --no-deps --wait backend nginx
   ```
5. 앞의 명령이 성공했으면 쓰지 않는 옛 앱 이미지를 지운다. 배포마다 쌓이면 디스크가 찬다. 이전 버전으로 되돌릴 때는 GHCR에서 다시 받는다.
   ```bash
   docker image prune -af --filter label=org.opencontainers.image.source=https://github.com/calmfrug/farmlink
   ```
6. `dc up -d --no-build --no-deps --dry-run mysql`을 실행한다. 아무것도 바꾸지 않는 명령이다. `Recreate`가 보이면 이 버전에서 MySQL 설정이 바뀐 것이다. "MySQL 버전과 설정 바꾸기"를 따른다. `deploy/mysql.cnf`의 내용이나 이 문서의 메모리 표만 바뀌면 `Recreate`가 보이지 않는다. 지난 배포와 `git diff <지난 sha> -- deploy/mysql.cnf docs/DEPLOY.md`로 견주고, 바뀌었으면 같은 절을 따른다.

`deploy/nginx.prod.conf`만 바뀌면 컨테이너가 다시 만들어지지 않는다. 이때는 `dc up -d --no-build --no-deps --force-recreate nginx`를 실행한다. 나머지 nginx 설정(`frontend/nginx-main.conf`, `frontend/nginx-common.conf`)은 이미지에 들어 있어 `IMAGE_TAG`를 함께 바꿔야 한다.

backend는 늘 하나만 띄운다. `up -d`는 옛 컨테이너를 멈춘 뒤 새 컨테이너를 띄운다. 두 개가 같은 DB를 쓰면 새 컨테이너가 옛 컨테이너의 일 배치를 실패로 바꾼다. 그래서 `--scale`이나 무중단 배포를 쓰지 않는다. 그동안 `/api/` 요청은 잠깐 503을 받는다.

backend의 종료 유예는 40초다(`stop_grace_period`). 응답하지 않는 푸시 서비스에 한 알림을 구독 5개로 보내던 중 멈추면 끝나는 데 25초가 걸렸다. Docker 기본값 10초에서는 결과를 쓰기 전에 강제 종료됐다.

이전 버전으로 되돌릴 때도 순서가 같다. `deploy/docker-compose.yml`이 없는 버전이면 `dc`의 `-f deploy/docker-compose.yml`을 `-f docker-compose.yml`로 바꿔 정의한다. 자동 백업이 없던 버전이면 먼저 타이머를 끈다("매일 자동 백업"). DB 스키마는 되돌아가지 않는다. 스키마까지 되돌리려면 "배포 전 백업으로 되돌리기"를 따른다.

V65 전의 앱은 시급 구직 글을 일당으로 보이고 일당 검색에도 넣는다. 그 버전으로 앱만 되돌릴 때는 `dc stop backend`로 새 등록을 먼저 막고 `SELECT COUNT(*) FROM seeker_post WHERE desired_wage_type = 'HOURLY'`가 0인지 본다. 0이 아니면 지금 버전을 다시 띄우고, 되돌리기는 V65 이후의 버전으로만 한다.

## MySQL 버전과 설정 바꾸기
MySQL 이미지는 패치 버전까지 고정한다(`mysql:8.4.13`). 버전은 `deploy/docker-compose.yml`에서 바꾸고, 앱 배포와 따로 적용한다. MySQL이 다시 뜨는 동안 `/api/`는 503이다. 먼저 `dc exec mysql mysqld --version`으로 지금 버전을 본다. 고정한 버전보다 높으면 적용하지 않고 `deploy/docker-compose.yml`의 버전을 그 버전으로 올린다.

메모리 값은 `deploy/prod.env`에 있으면 Compose의 기본값보다 먼저 쓰인다. 이 문서의 메모리 표가 바뀌었으면 적용 명령보다 먼저 `deploy/prod.env`의 세 값을 표에 맞춘다. `deploy/mysql.cnf`의 내용만 바뀌면 컨테이너가 다시 만들어지지 않으므로 MySQL을 띄우는 명령에 `--force-recreate`를 붙인다.

바이너리 로그를 켠 채 쓰던 서버는 끄기 전에 한 번 지운다. 끈 뒤에는 MySQL이 옛 파일을 지우지 않아 디스크에 계속 남는다. `deploy/backup.sh`가 성공한 것을 확인하고, 아래 적용 명령보다 먼저 실행한다.

```bash
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot' <<'SQL'
RESET BINARY LOGS AND GTIDS;
SHOW BINARY LOGS;
SQL
```

적용 명령이다.

```bash
(
set -e
deploy/backup.sh
dc pull mysql
dc stop backend
dc up -d --no-build --no-deps --wait mysql
dc up -d --no-build --no-deps --wait backend nginx
)
```

중간에 실패하면 거기서 멈춘다. MySQL을 띄우다 실패했으면 backend는 꺼진 채다. `dc logs mysql`을 보고, 원인을 바로 고칠 수 없으면 이전 커밋을 checkout해 `dc up -d --no-build --no-deps --wait mysql`부터 다시 실행한다. 끝나면 `docker image ls mysql`로 옛 이미지를 확인하고 `docker image rm mysql:<옛 버전>`으로 지운다.

MySQL의 종료 유예는 60초다. Docker 기본값 10초 안에 메모리의 변경을 디스크에 다 쓰지 못하면 강제로 끝나고, 다음 기동이 복구부터 한다.

바이너리 로그는 끈다(`--skip-log-bin`). MySQL 8.4.13의 기본값은 켜짐, 30일 보관이다(`SHOW VARIABLES`로 확인). 복제가 없고 백업은 `mysqldump`라 이 로그를 읽는 곳이 없다. 마지막 백업 뒤의 변경은 되살릴 수 없다.

## DB 계정 나누기
앱 계정은 행만 읽고 쓰고, 스키마는 마이그레이션 계정이 바꾼다. 앱에 SQL을 끼워 넣는 결함이 생겨도 테이블을 지우지 못하게 하려는 것이다. `deploy/mysql-accounts.sh`가 두 계정의 권한을 정한다. 새 서버는 MySQL이 처음 뜰 때 저절로 돈다.

계정이 하나이던 서버는 이 버전을 처음 배포할 때 "새 버전 배포" 대신 아래 순서를 한 번 따른다.

1. `deploy/backup.sh`로 백업한다.
2. `git fetch && git checkout <배포할 sha>`를 하고, `deploy/prod.env`에 `DB_MIGRATION_USERNAME`과 `DB_MIGRATION_PASSWORD`를 더하고 `IMAGE_TAG`를 바꾼다.
3. 적용한다.
   ```bash
   (
   set -e
   dc pull backend nginx
   dc stop backend
   dc up -d --no-build --no-deps --wait mysql
   dc exec -T mysql /docker-entrypoint-initdb.d/mysql-accounts.sh
   dc up -d --no-build --no-deps --wait backend nginx
   )
   ```
4. 앱 계정의 권한을 본다. 권한이 없다는 뜻의 `USAGE` 줄과 `SELECT, INSERT, UPDATE, DELETE` 줄만 보여야 한다.
   ```bash
   dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -e "SHOW GRANTS FOR \`$MYSQL_USER\`"'
   ```

스크립트를 빠뜨리면 backend가 `Access denied for user '<DB_MIGRATION_USERNAME>'`으로 뜨지 못한다. 스크립트를 돌리고 backend를 다시 띄운다. 마이그레이션 계정의 비밀번호를 바꿀 때도 `deploy/prod.env`를 고치고 3단계를 다시 한다.

두 계정의 이름이 같으면 스크립트와 backend가 모두 실패한다.

스키마가 같은 이전 버전으로 되돌릴 때는 권한을 되돌리지 않아도 된다. 계정을 나누기 전 버전이 스키마를 바꿔야 하면(더 오래된 백업을 복구할 때) 그 버전을 띄우기 전에 앱 계정에 권한을 돌려준다. 다시 새 버전으로 올릴 때 3단계를 한 번 더 한다.

```bash
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -e "GRANT ALL ON \`$MYSQL_DATABASE\`.* TO \`$MYSQL_USER\`"'
```

## 인증서 갱신
갱신은 webroot 방식이다. 80 포트를 쓰는 nginx가 `deploy/acme/`의 확인 파일을 준다. 서버를 멈추지 않는다.

certbot을 패키지로 설치하면 자동 갱신 타이머가 함께 켜질 수 있다. 첫 발급이 standalone이라 이 타이머는 80 포트를 열려다 실패한다. `sudo systemctl disable --now certbot.timer`로 끈다.

systemd 타이머가 매일 04:17과 부팅 5분 뒤에 갱신을 확인한다. 서버를 꺼 두는 날이 있어 하루 한 번만으로는 놓칠 수 있다. 만료가 멀면 certbot은 아무것도 하지 않는다.

저장소 루트에서 실행한다. `command -v certbot`이 `/usr/bin/certbot`이 아니면 `farmlink-certbot.service`의 경로를 그 값으로 바꿔 넣는다.

```bash
sed "s|@REPO@|$PWD|" deploy/farmlink-certbot.service | sudo tee /etc/systemd/system/farmlink-certbot.service
sudo install -m 0644 deploy/farmlink-certbot.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now farmlink-certbot.timer
systemctl list-timers farmlink-certbot.timer
```

마지막 명령의 `NEXT`에 다음 시각이 보이면 등록된 것이다. root의 crontab에 넣었던 `certbot renew` 줄은 지운다. 등록한 뒤 `sudo certbot renew --dry-run --webroot -w "$PWD/deploy/acme"`로 확인한다. 갱신이 실패했는지는 `systemctl status farmlink-certbot.service`와 `journalctl -u farmlink-certbot.service`로 본다.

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
| 관리자 로그인 | 성공. 세션 쿠키에 `Secure`, `HttpOnly`. 첫 로그인은 비밀번호 변경 화면으로 간다. 바꾼 뒤 인증 앱 등록 화면으로 간다. 등록한 뒤에는 로그인할 때 인증번호도 넣는다. `ADMIN_PASSWORD`를 지우고 `dc up -d --no-build --no-deps --wait backend`로 다시 띄워도 뜬다 |
| 공고 등록 → 지원 → 수락 | 일반회원 두 명으로 끝까지 된다 |
| `free -m`, `docker stats --no-stream` | 메모리가 남고 다시 시작한 컨테이너가 없다 |

### 배포 확인 기록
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
| 인증서 갱신 시험 | `certbot renew --dry-run --webroot`가 성공. 명령은 위 [인증서 갱신](#인증서-갱신)에 있다 |

## 가동 확인
Docker는 끝난 컨테이너만 다시 띄운다. 떠 있지만 unhealthy인 컨테이너는 그대로 둔다. 서버가 통째로 멈추면 서버 안에서는 알릴 수 없다. 그래서 서버 밖의 가동 확인 서비스(UptimeRobot 등)가 주기적으로 부르고 실패하면 메일을 보내게 한다. 가입은 사람이 한다. 무료로 쓸 수 있는 조건은 그 서비스의 약관에서 확인한다.

| 확인할 주소 | 기대 | 실패하면 |
|---|---|---|
| `https://<APP_DOMAIN>/healthz` | 200 | 서버, nginx, 도메인, 인증서 가운데 하나가 멈췄다 |
| `https://<APP_DOMAIN>/api/jobs?size=1` | 200 | `/healthz`가 200이면 backend나 MySQL이 멈췄다. nginx는 떠 있어 `/healthz`만으로는 알 수 없다 |

- 5분마다 GET으로 부르고, 두 번 이어 실패하면 알리게 한다. 배포와 백업 중에는 `/api/`가 잠깐 503이다.
- 인증서 만료 알림이 있으면 함께 켠다.
- 등록한 뒤 `dc stop backend`로 멈춰 메일이 오는지 한 번 확인하고 `dc up -d --no-build --no-deps --wait backend`로 띄운다.
- 서버를 일부러 꺼 두는 동안은 확인을 멈춘다.

알림을 받으면 `dc ps`로 상태를 보고, 멈춘 컨테이너의 로그를 `dc logs --tail 200 <서비스>`로 본다. unhealthy인 채 남은 컨테이너는 `dc restart <서비스>`로 다시 띄운다.

### 일 배치와 백업의 실패 알림
위의 두 주소로는 일 배치와 자동 백업의 실패를 알 수 없다. 두 작업은 성공할 때 서버 밖의 확인 서비스(Healthchecks.io 등)를 부른다. 정한 시간 안에 신호가 없으면 그 서비스가 메일을 보낸다. 서버가 꺼졌거나 타이머가 등록되지 않아 작업이 돌지 않은 경우도 잡는다. 가입은 사람이 하고, 무료로 쓸 수 있는 조건은 그 서비스의 약관에서 확인한다.

1. 확인 서비스에 확인 항목 두 개를 만든다. 신호는 GET이고 본문이 없다.

   | 항목 | 신호가 오는 때 | 주기 | 유예 |
   |---|---|---|---|
   | 일 배치 | 매일 00:10. 실패하면 02:40까지 세 번 다시 돈다 | 1일 | 3시간 |
   | 자동 백업 | 매일 04:40. 실패하면 5분 간격으로 두 번 다시 돈다 | 1일 | 2시간 |

2. 받은 주소를 `deploy/prod.env`의 `DAILY_BATCH_PING_URL`과 `BACKUP_PING_URL`에 넣는다. 주소를 아는 사람은 신호를 꾸밀 수 있으므로 저장소나 이슈에 적지 않는다.
3. `dc up -d --no-build --no-deps --wait backend`로 일 배치의 주소를 적용한다. 백업은 돌 때마다 `deploy/prod.env`를 읽어 따로 적용할 것이 없다.
4. 신호가 가는지 본다. 백업은 `sudo systemctl start farmlink-backup.service`를 실행한다. 일 배치는 관리자 배치 화면에서 어제 날짜로 실행한다. 확인 서비스에 받은 시각이 보여야 한다.
5. 메일이 오는지 본다. 신호를 한 번 받은 항목의 주기와 유예를 가장 짧게 줄이고 기다린다. 메일을 받으면 표의 값으로 되돌린다.

- 메일을 받으면 일 배치는 관리자 배치 화면에서, 백업은 `journalctl -u farmlink-backup.service`에서 결과를 본다. 작업이 성공했으면 신호만 실패한 것이다. backend 로그나 위 명령의 출력에 `성공 신호를 보내지 못했`으로 시작하는 줄이 있다.
- 밀린 날짜나 옛 날짜의 일 배치는 성공해도 신호를 보내지 않는다. 배포 전 백업도 보내지 않는다.
- 서버를 일부러 꺼 두는 동안은 두 항목을 멈춘다.

## 로그에서 요청 찾기
nginx는 요청마다 요청 ID를 정해 접근 로그 끝에 `request_id=`로 남기고 backend에 넘긴다. backend는 그 요청이 남기는 로그의 대괄호 안에 같은 값을 적고, 응답 헤더 `X-Request-Id`로도 돌려준다. 정상으로 끝난 요청은 backend 로그에 줄이 없을 수 있다.

```bash
dc logs --no-log-prefix nginx | grep -E 'request_time=([1-9]|[0-9]{2,})\.'
dc logs nginx backend | grep <요청 ID>
```

첫 명령은 1초 넘게 걸린 요청을 찾는다. `request_time`은 nginx가 요청을 받기 시작해 응답을 다 보낼 때까지고 `upstream_time`은 backend가 답할 때까지다. `request_time`만 크면 이용자의 회선이 느린 것이다. 두 로그의 시각은 한국 시각이고 `+09:00`이 붙는다.

주소에 `admin`이 있으면 `?` 뒤를 남기지 않는다. 관리자가 찾은 이름과 이메일이 로그에 쌓이지 않게 하려는 것이다. 같은 이유로 `/api/admin/` 요청이 backend에 닿지 못해도 nginx 오류 로그에 원인이 남지 않는다. 접근 로그에서 503과 요청 ID를 찾고, 원인은 같은 때 다른 API가 남긴 오류 로그에서 본다.

## DB가 잠겨 느릴 때
운영 MySQL은 메모리를 아끼려고 `performance_schema`를 끈다. `sys.innodb_lock_waits`와 문장별 통계는 쓸 수 없다. 아래 SQL은 꺼진 상태에서도 된다.

```bash
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -t' <<'SQL'
SELECT trx_mysql_thread_id AS id, trx_state, TIMESTAMPDIFF(SECOND, trx_started, UTC_TIMESTAMP()) AS sec, trx_rows_locked, trx_query
FROM information_schema.innodb_trx ORDER BY trx_started;
SQL
```

`LOCK WAIT`인 줄이 기다리는 트랜잭션이고, 대개 가장 오래된 `RUNNING`이 잠금을 쥔 쪽이다. 기다리는 인덱스와 마지막 교착은 `SHOW ENGINE INNODB STATUS\G`에 나온다. 결과에는 개인정보가 있을 수 있어 밖에 붙이지 않는다. 문장별 통계가 필요하면 같은 데이터를 로컬에 복구해 `performance_schema`를 켜고 잰다.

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

건수가 맞으면 다시 보낸다. 발송기는 `send_after`에서 24시간이 지난 알림을 보내지 않으므로 이 값도 지금으로 바꾼다.

```bash
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"' <<'SQL'
UPDATE notification_outbox
SET status = 'PENDING', attempt_count = 0, last_error = NULL, send_after = NOW(), next_attempt_at = NOW()
WHERE status = 'FAILED' AND last_error = 'HTTP 400' AND created_at >= '2026-12-25 09:00:00';
SELECT ROW_COUNT();
SQL
```

30초 안에 발송기가 다시 보내기 시작한다. 결과는 관리자 화면의 외부 알림 발송 현황에서 본다. 다시 `HTTP 400`이 나오면 배포한 버전이 고쳐지지 않은 것이다.

## 암호화 키 교체
1. `deploy/prod.env`의 `PRIVACY_ENCRYPTION_KEYS`에 새 키를 쉼표로 더하고(`1=...,2=...`) `PRIVACY_ACTIVE_KEY_VERSION`을 새 버전으로 바꾼 뒤 `dc up -d --no-build --no-deps --wait backend`로 다시 띄운다.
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
저장소 루트에서 실행한다.

```bash
deploy/backup.sh
```

- DB와 사진의 시점을 맞추려고 backend를 멈춘다. 그동안 `/api/`는 503이다. 성공하든 실패하든 끝나면 backend를 띄운다. 돌리기 전에 꺼져 있었어도 띄운다.
- `~/farmlink-backup/20261225-041700/`처럼 날짜가 붙은 폴더에 `db.sql.gz`와 `uploads.tar.gz`가 생긴다. 두 파일이 모두 만들어진 뒤에만 이 이름이 붙는다.
- 실패하면 0이 아닌 값으로 끝나고 지난 백업은 그대로 둔다.
- 성공하면 최근 3개만 남기고 오래된 폴더를 지운다. 개수는 `BACKUP_KEEP`, 위치는 `BACKUP_DIR`(절대경로)로 바꾼다. 백업마다 사진 전체가 들어가므로 `df -h`로 남은 디스크를 본다.
- 폴더 이름은 서버 시간대의 시각이다.
- 배포 전과 서버를 정리하기 전에 사람이 돌리고 마지막 줄이 `백업했다`인지 본다.

### 매일 자동 백업
systemd 타이머가 매일 한국 시각 04:40에 `deploy/backup.sh --online`을 돌린다. 서버를 꺼 두어 지나간 회차는 켜진 뒤에 돌린다. 실패하면 5분 뒤 다시 시도하고 한 시간에 세 번까지 시작한다. 저장소 루트에서, docker를 쓸 수 있는 계정으로 등록한다.

```bash
sed "s|@REPO@|$PWD|; s|@USER@|$USER|" deploy/farmlink-backup.service | sudo tee /etc/systemd/system/farmlink-backup.service
sudo install -m 0644 deploy/farmlink-backup.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now farmlink-backup.timer
sudo systemctl start farmlink-backup.service
ls ~/farmlink-backup/daily
```

타이머 파일은 복사해 설치하므로 새 버전을 배포해도 바뀌지 않는다. `deploy/farmlink-backup.timer`가 바뀐 버전이면 배포한 뒤 다시 설치하고 `NEXT`가 한국 시각 04:40(UTC 19:40)인지 본다. 지난 회차가 있으면 바로 한 번 돈다.

```bash
sudo install -m 0644 deploy/farmlink-backup.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl restart farmlink-backup.timer
systemctl list-timers farmlink-backup.timer
```

- backend를 멈추지 않는다. DB는 한 시점의 값이다. 사진은 DB를 담은 뒤에 읽으므로, 그사이 지운 사진은 백업의 DB에 행만 남고 새로 올린 사진은 파일만 남는다.
- `~/farmlink-backup/daily/`에 최근 7개를 남긴다. 배포 전 백업은 지우지 않는다. 백업마다 사진 전체가 들어가므로 사진이 늘면 `df -h`를 본다. 개수를 줄이려면 `sudo systemctl edit farmlink-backup.service`로 `[Service]`에 `Environment=BACKUP_KEEP=<개수>`를 넣는다.
- 배포 전 백업과 동시에 돌지 않는다. 배포 전 백업이 "다른 백업이 돌고 있다"로 실패하면 끝난 뒤 다시 한다.
- `deploy/farmlink-backup.service`가 없는 옛 버전으로 저장소를 되돌리기 전에 `sudo systemctl disable --now farmlink-backup.timer`로 끄고 `sudo systemctl stop farmlink-backup.service`로 멈춘다. 옛 `backup.sh`는 `--online`을 몰라 매일 backend를 멈춘다. 다시 올린 뒤 `sudo systemctl enable --now farmlink-backup.timer`로 켠다.
- 실패 알림은 "일 배치와 백업의 실패 알림"에서 등록한다. 결과는 `systemctl status farmlink-backup.service`와 `journalctl -u farmlink-backup.service`로 본다.
- 마지막 백업 뒤의 변경은 되살릴 수 없다. 타이머가 돌면 잃는 데이터는 많아야 하루치다. 바이너리 로그가 없어 특정 시각으로 되돌릴 수도 없다.

### 서버 밖에 두기
서버 안의 백업은 서버를 잃으면 함께 없어진다. 자동으로 옮기지 않으므로 다른 컴퓨터에서 가져온다. 받은 폴더에는 개인정보가 있으니 접근을 제한한다.

```bash
rsync -a <서버>:farmlink-backup/ ~/farmlink-backup/
```

### 복구
빈 환경에서 한다. `deploy/prod.env`에는 백업할 때 쓰던 암호화 키와 `IMAGE_TAG`를 넣는다. 새 서버면 "첫 배포"의 1~5단계를 먼저 끝낸다.

```bash
dc pull && deploy/restore.sh ~/farmlink-backup/<백업 폴더>
```

- 백업 파일이 깨졌거나 DB에 테이블이 하나라도 있으면 아무것도 바꾸지 않고 실패한다.
- DB나 사진을 넣다가 실패하면 거기서 멈추고 backend를 띄우지 않는다. 원인을 고친 뒤 DB를 비우고 `deploy/restore.sh`를 다시 실행한다.
  ```bash
  dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -e "DROP DATABASE \`$MYSQL_DATABASE\`; CREATE DATABASE \`$MYSQL_DATABASE\`"'
  ```

### 배포 전 백업으로 되돌리기
새 버전의 스키마까지 되돌릴 때 쓴다. 자동 백업이 없던 버전으로 가면 먼저 타이머를 끈다("매일 자동 백업"). **백업한 뒤에 생긴 데이터는 사라진다.** 아래 명령은 백업 파일이 성한지 확인한 뒤에 DB를 지운다. `deploy/prod.env`의 `IMAGE_TAG`를 백업할 때 버전으로 바꾸고 `git checkout <같은 sha>`를 한 뒤 실행한다. `deploy/restore.sh`가 없는 옛 버전이면 checkout하기 전에 Compose 경로를 옛 위치로 바꿔 복사하고, 아래 `restore`에 `deploy/restore-old.sh`를 넣는다. 고치지 않고 복사하면 DB를 지운 뒤에 복구가 실패한다. `dc`도 "새 버전 배포"의 안내대로 다시 정의한다.

```bash
sed 's#-f deploy/docker-compose.yml#-f docker-compose.yml#' deploy/restore.sh > deploy/restore-old.sh
chmod +x deploy/restore-old.sh
```

```bash
(
set -e
from=~/farmlink-backup/<백업 폴더>
restore=deploy/restore.sh
[ -x "$restore" ]
gzip -t "$from/db.sql.gz" "$from/uploads.tar.gz"
dc pull backend nginx
dc stop backend
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -e "DROP DATABASE \`$MYSQL_DATABASE\`; CREATE DATABASE \`$MYSQL_DATABASE\`"'
"$restore" "$from"
)
```

백업 뒤에 올라온 사진은 볼륨에 남는다. DB에 행이 없는 사진은 backend가 뜰 때 `orphaned/`로 옮긴다.

로컬의 빈 환경에서 백업과 복구를 돌려 모든 표의 체크섬과 행 수, 사진 파일의 해시, 관리자 로그인이 같은 것을 확인했다. 복구가 도중에 실패한 뒤 DB를 비우고 다시 복구하는 것도 확인했다(2026-12-25).

## 비용과 자원 정리
만들기 전에 AWS 요금 계산기로 인스턴스, 디스크, 공인 IPv4의 월 비용을 확인하고 예산 알림을 건다. 상시 가동하지 않는다. 인스턴스를 중지해도 디스크와 고정 IP 요금은 계속 나간다.

정리 순서
1. 남길 데이터를 백업해 서버 밖으로 옮긴다.
2. 인스턴스를 종료(terminate)한다.
3. 디스크(EBS 볼륨)와 스냅샷이 지워졌는지 확인한다.
4. 고정 IP를 해제한다.
5. DuckDNS 레코드를 지운다.
6. 다음 청구서에서 남은 요금이 없는지 확인한다.

## Flyway가 실패했을 때
새 버전의 스키마 변경이 도중에 실패하면 backend가 뜨지 못하고 되풀이해 다시 시작한다. 로그에 `Migration of schema ... failed`가 한 번 나오고, 그 뒤로는 `Detected failed migration to version ...`만 나온다. MySQL은 스키마를 바꾸는 문장마다 커밋하므로 앞 문장은 이미 적용됐을 수 있다. 실패 기록만 지우고 다시 띄우면 같은 문장에서 또 실패할 수 있다.

1. `dc stop backend`로 다시 시작을 멈춘다.
2. `dc logs backend`에서 처음 실패한 문장과 MySQL 오류를 찾는다.
3. 어느 버전이 실패했는지 본다. `success`가 0인 행이다.
   ```bash
   dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"' <<'SQL'
   SELECT installed_rank, version, description, success
   FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 5;
   SQL
   ```
4. 저장소의 `backend/src/main/resources/db/migration/`에서 그 버전의 파일을 열고, `SHOW CREATE TABLE <테이블>`과 견줘 어디까지 적용됐는지 확인한다.
5. 둘 중 하나로 정리한다.
   - 적용된 것이 새 컬럼이나 인덱스뿐이면 그것을 `ALTER TABLE ... DROP ...`으로 되돌리고 실패 기록을 지운다: `DELETE FROM flyway_schema_history WHERE success = 0;`
   - 데이터를 바꿨거나 어디까지 적용됐는지 모르면 "배포 전 백업으로 되돌리기"를 따른다.
6. 원인을 고친 버전이나 이전 버전을 `IMAGE_TAG`에 넣고 "새 버전 배포"의 3~4단계로 띄운다. 원인이 디스크 부족처럼 서버에 있었으면 그것을 고치고 같은 버전을 띄운다.
7. 3단계의 SQL을 다시 돌려 `success`가 모두 1인지 확인한다.

## 실패할 때
| 증상 | 확인할 것 |
|---|---|
| Compose가 `APP_DOMAIN is required`로 멈춘다 | `--env-file deploy/prod.env`를 썼는지, 값이 비지 않았는지 |
| 이미지를 받지 못한다 | `IMAGE_TAG`가 40자 sha인지, 그 커밋의 이미지가 GHCR에 있는지, 패키지가 public인지. 그 커밋의 CI가 실패했으면 이미지가 없다 |
| nginx가 되풀이해 다시 뜬다 | `dc logs nginx`. `deploy/certs/`에 두 파일이 있고 그룹이 101인지 |
| backend가 healthy가 되지 않는다 | `dc logs backend`. 암호화 키, `DB_URL` 중 빈 값이 있는지. 관리자가 아직 없는 DB면 `ADMIN_EMAIL`, `ADMIN_PASSWORD`도 |
| `dc logs backend`에 `Detected failed migration`이 나온다 | "Flyway가 실패했을 때"를 따른다 |
| `deploy/backup.sh`가 실패한다 | 마지막 줄의 이유와 `df -h`. 지난 백업은 남아 있다. `dc ps`로 backend가 다시 떴는지도 본다. 백업 도중 서버가 꺼졌으면 backend가 꺼진 채다. `dc up -d --no-build --no-deps --wait backend`로 띄운다 |
| 모든 API가 400이다 | 접속 주소가 `APP_DOMAIN`과 같은지. IP로 접속하면 400이다 |
| 컨테이너가 종료 코드 137로 끝난다 | 메모리가 모자랐다. 인스턴스 크기와 메모리 값을 표와 맞춘다 |
| 한 곳에서 여러 명이 쓸 때만 접속이 느리거나 안 된다 | `sudo iptables -nvL FARMLINK-CONNLIMIT`의 `pkts`가 느는지. 늘면 그 IP가 연결 100개를 넘었다 |
| 인증서 발급이 실패한다 | DuckDNS가 서버 IP를 가리키는지, 80 포트가 열렸는지 |
| backend 로그에 `Access denied for user`가 나온다 | 계정이 마이그레이션 계정이면 "DB 계정 나누기"의 스크립트를 돌렸는지 |
| MySQL 비밀번호를 바꿨는데 접속이 안 된다 | 비밀번호는 볼륨을 처음 만들 때만 적용된다. DB 안에서 바꾼다 |
