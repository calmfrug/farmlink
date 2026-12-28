#!/usr/bin/env python3
"""서버 두 대 확인(#609): backend JVM 두 개를 MySQL 하나에 붙여 푸시와 일 배치가 겹치는지 본다.

사용: backend/perf/two-servers.py [push|start|restart|rerun|boot ...] (기본은 모두)
  push     보낼 차례인 알림을 두 서버가 함께 보낸다.
  start    한 번도 돌지 않은 기준일의 배치를 두 서버가 같은 시각에 시작한다.
  restart  마지막 실행이 FAILED인 배치를 두 서버가 같은 시각에 다시 시작한다.
  rerun    마지막 실행이 COMPLETED인 배치를 두 서버가 같은 시각에 다시 시작한다.
  boot     한 서버가 배치를 돌리는 동안 다른 서버를 띄운다.
환경 변수: TWO_SERVERS_OUT(로그와 결과 폴더), TWO_SERVERS_ROUNDS(기본 10), TWO_SERVERS_PUSH_ROWS(기본 4000)
필요: Docker, Java 21. backend/build/libs/app.jar를 새로 만든다.
"""
import collections
import datetime
import os
import pathlib
import re
import socket
import subprocess
import sys
import time
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent.parent
OUT = pathlib.Path(os.environ.get("TWO_SERVERS_OUT", ROOT / "backend/build/two-servers"))
ROUNDS = int(os.environ.get("TWO_SERVERS_ROUNDS", "10"))
PUSH_ROWS = int(os.environ.get("TWO_SERVERS_PUSH_ROWS", "4000"))
TICK_SECONDS = 15
MYSQL = "two-servers-mysql"
NEVER = "-"
servers = []
# 공고 40개에 작업자 500명. 0~9는 지난 날짜의 수락, 10~19는 내일 작업의 수락, 20~29는 어제가 작업일인 답하지 않은 지원, 30~39는 응답 기한이 지난 지원이다.
BATCH_SEED = """
START TRANSACTION;
SET @poster = (SELECT id FROM member WHERE email = 'poster1@demo.local');
INSERT INTO member (email, password, name, member_type, grade_code, created_at, updated_at)
  WITH RECURSIVE n AS (SELECT 0 i UNION ALL SELECT i + 1 FROM n WHERE i < 499)
  SELECT CONCAT('w', i, '@two-servers.test'), 'x', CONCAT('작업자', i), 'USER',
    (SELECT grade_code FROM grade_policy ORDER BY sort_order LIMIT 1), NOW() - INTERVAL 40 DAY, NOW() - INTERVAL 40 DAY FROM n;
INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address, start_time, headcount,
    daily_wage, description, work_detail, first_work_date, last_work_date, status, created_at, updated_at)
  WITH RECURSIVE n AS (SELECT 0 i UNION ALL SELECT i + 1 FROM n WHERE i < 39),
    d AS (SELECT i, CURDATE() + INTERVAL (CASE WHEN i < 10 THEN -1 - i WHEN i < 20 THEN 1 WHEN i < 30 THEN -1 ELSE 20 END) DAY day FROM n)
  SELECT @poster, CONCAT('두 서버 ', i), '47', 'FRUIT', 'HARVEST', '경북', '08:00', 50, 100000, '설명', '수확', day, day,
    IF(i < 20, 'CLOSED', 'OPEN'), NOW() - INTERVAL 20 DAY, NOW() - INTERVAL 20 DAY FROM d;
INSERT INTO job_post_date (job_post_id, work_date, accepted_count)
  SELECT id, first_work_date, IF(status = 'CLOSED', 50, 0) FROM job_post WHERE title LIKE '두 서버 %';
INSERT INTO job_application (job_post_id, applicant_id, status, applied_at, decided_at, accepted_at)
  SELECT p.id, m.id, IF(p.status = 'CLOSED', 'ACCEPTED', 'APPLIED'), NOW() - INTERVAL 15 DAY,
    IF(p.status = 'CLOSED', NOW() - INTERVAL 14 DAY, NULL), IF(p.status = 'CLOSED', NOW() - INTERVAL 14 DAY, NULL)
  FROM job_post p JOIN member m ON m.email LIKE 'w%@two-servers.test'
    AND CAST(SUBSTRING(m.name, 4) AS UNSIGNED) DIV 50 = CAST(SUBSTRING(p.title, 6) AS UNSIGNED) MOD 10
  WHERE p.title LIKE '두 서버 %';
INSERT INTO job_application_date (application_id, work_date)
  SELECT a.id, p.first_work_date FROM job_application a JOIN job_post p ON p.id = a.job_post_id
  WHERE p.title LIKE '두 서버 %';
INSERT INTO work_schedule (application_id, worker_id, work_date, checkin_code)
  SELECT a.id, a.applicant_id, p.first_work_date, '000001'
  FROM job_application a JOIN job_post p ON p.id = a.job_post_id
  WHERE p.title LIKE '두 서버 %' AND a.status = 'ACCEPTED';
COMMIT;"""


def mysql_command(*options):
    return ["docker", "exec", "-i", "-e", "MYSQL_PWD=root", MYSQL, "mysql", "-h127.0.0.1", "-uroot", "-N", "-B",
            "--default-character-set=utf8mb4", *options, "farmlink"]


def sql(text):
    done = subprocess.run(mysql_command(), input=text, capture_output=True, text=True)
    if done.returncode:
        raise RuntimeError(done.stderr)
    return [line.split("\t") for line in done.stdout.splitlines()]


def wait_until(check, what, seconds=120, interval=0.5):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if check():
            return
        time.sleep(interval)
    raise TimeoutError(what)


def start_mysql():
    subprocess.run(["docker", "rm", "-fv", MYSQL], capture_output=True)
    subprocess.run(
        ["docker", "run", "-d", "--name", MYSQL, "-e", "MYSQL_ROOT_PASSWORD=root", "-e", "MYSQL_DATABASE=farmlink",
         "-p", "127.0.0.1::3306", "mysql:8.4", "--character-set-server=utf8mb4",
         "--collation-server=utf8mb4_0900_ai_ci", "--default-time-zone=+09:00"],
        check=True, capture_output=True)
    wait_until(lambda: subprocess.run(mysql_command("-e", "SELECT 1"), capture_output=True).returncode == 0, "MySQL")
    port = subprocess.check_output(["docker", "port", MYSQL, "3306/tcp"], text=True).split()[0]
    return port.rsplit(":", 1)[1]


class Server:
    def __init__(self, name, db_port, cron=NEVER, retry_cron=NEVER, poll_ms=86_400_000):
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", 0))
            self.port = probe.getsockname()[1]
        self.log = OUT / f"{name}.log"
        environment = {
            **os.environ,
            "SPRING_PROFILES_ACTIVE": "demo",
            "DB_URL": f"jdbc:mysql://127.0.0.1:{db_port}/farmlink?characterEncoding=UTF-8"
                      "&connectionTimeZone=Asia/Seoul&allowPublicKeyRetrieval=true&useSSL=false",
            "DB_USERNAME": "root", "DB_PASSWORD": "root", "ALLOWED_HOSTS": "localhost,127.0.0.1",
            "ADMIN_EMAIL": "admin@two-servers.test", "ADMIN_PASSWORD": "two-servers-1234",
            "DEMO_PASSWORD": "two-servers-1234", "PRIVACY_ACTIVE_KEY_VERSION": "1",
            "PRIVACY_ENCRYPTION_KEYS": "1=MDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDA=",
            "UPLOAD_DIR": str(OUT / "uploads"),
        }
        self.process = subprocess.Popen(
            ["java", "-Duser.timezone=Asia/Seoul", "-jar", str(ROOT / "backend/build/libs/app.jar"),
             f"--server.port={self.port}", f"--farmlink.batch.cron={cron}",
             f"--farmlink.batch.retry-cron={retry_cron}", f"--farmlink.push.poll-ms={poll_ms}"],
            env=environment, stdout=self.log.open("w"), stderr=subprocess.STDOUT)
        servers.append(self)

    def healthy(self):
        if self.process.poll() is not None:
            raise RuntimeError(f"서버가 끝났다: {self.log}")
        try:
            return urllib.request.urlopen(f"http://127.0.0.1:{self.port}/actuator/health", timeout=2).status == 200
        except OSError:
            return False

    def ready(self):
        wait_until(self.healthy, f"{self.log.name} 기동")
        return self

    def text(self):
        return self.log.read_text(errors="replace")


def stop_servers():
    for server in servers:
        server.process.terminate()
    for server in servers:
        try:
            server.process.wait(40)
        except subprocess.TimeoutExpired:
            server.process.kill()
    servers.clear()


def load(dump):
    subprocess.run(mysql_command(), input=dump, check=True, capture_output=True)


def reset(dump):
    subprocess.run(["docker", "exec", "-i", "-e", "MYSQL_PWD=root", MYSQL, "mysql", "-uroot", "-e",
                    "DROP DATABASE farmlink; CREATE DATABASE farmlink"], check=True, capture_output=True)
    load(dump)


def dump_database(*tables):
    return subprocess.check_output(
        ["docker", "exec", "-e", "MYSQL_PWD=root", MYSQL, "mysqldump", "-uroot", "--hex-blob", "farmlink", *tables],
        stderr=subprocess.DEVNULL)


def cron_after(seconds):
    at = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=9))) + datetime.timedelta(seconds=seconds)
    return f"{at.second} {at.minute} {at.hour} * * *"


def executions():
    return sql("SELECT e.JOB_EXECUTION_ID, e.JOB_INSTANCE_ID, e.STATUS, e.START_TIME, e.END_TIME"
               " FROM BATCH_JOB_EXECUTION e ORDER BY e.JOB_EXECUTION_ID")


def idle():
    return not sql("SELECT 1 FROM BATCH_JOB_EXECUTION WHERE STATUS IN ('STARTING','STARTED','STOPPING')")


def domain_state():
    tables = {
        "application": "SELECT status, COUNT(*) FROM job_application GROUP BY status ORDER BY status",
        "post": "SELECT status, COUNT(*) FROM job_post GROUP BY status ORDER BY status",
        "schedule": "SELECT attendance, COUNT(*) FROM work_schedule GROUP BY attendance ORDER BY attendance",
        "notification": "SELECT type, COUNT(*) FROM notification GROUP BY type ORDER BY type",
        "outbox": "SELECT type, COUNT(*) FROM notification_outbox GROUP BY type ORDER BY type",
        "settlement": "SELECT status, COUNT(*), SUM(amount) FROM settlement GROUP BY status ORDER BY status",
        "grade": "SELECT COUNT(*) FROM grade_history",
        "stat": "SELECT * FROM daily_stat ORDER BY stat_date, region_code",
        "duplicated": "SELECT type, member_id, job_post_id, application_id, COUNT(*) FROM notification"
                      " GROUP BY 1, 2, 3, 4 HAVING COUNT(*) > 1 LIMIT 5",
    }
    return {name: sql(query) for name, query in tables.items()}


def errors(server, offset=0):
    found = re.findall(r"(?:ERROR|WARN) .*|^(?:Caused by: )?[\w.]+Exception.*", server.text()[offset:], re.M)
    found = [line for line in found if "AbstractListenerFactoryBean" not in line]
    return collections.Counter(re.sub(r"\d+", "N", line)[:200] for line in found)


def push(db_port, base):
    pair = [Server(f"push-{n}", db_port, poll_ms=1000) for n in "ab"]
    [server.ready() for server in pair]
    sql(f"""
SET SESSION cte_max_recursion_depth = 100000;
START TRANSACTION;
DELETE FROM notification_outbox;
SET @member = (SELECT MIN(id) FROM member WHERE email LIKE 'worker%');
SET @post = (SELECT MIN(id) FROM job_post);
INSERT INTO push_subscription (member_id, endpoint, p256dh, auth, created_at, updated_at)
  VALUES (@member, 'https://fcm.googleapis.com/two-servers', 'x', 'x', NOW(), NOW());
SET @before = (SELECT COALESCE(MAX(id), 0) FROM notification);
INSERT INTO notification (member_id, type, message, job_post_id, created_at)
  WITH RECURSIVE n AS (SELECT 1 i UNION ALL SELECT i + 1 FROM n WHERE i < {PUSH_ROWS})
  SELECT @member, 'APPLICATION_ACCEPTED', '내일 작업이 있습니다.', @post, NOW() FROM n;
INSERT INTO notification_outbox (notification_id, member_id, type, send_after, next_attempt_at, created_at)
  SELECT id, member_id, type, NOW() - INTERVAL 1 MINUTE, NOW() - INTERVAL 1 MINUTE, NOW()
  FROM notification WHERE id > @before;
COMMIT;""")
    wait_until(lambda: not sql("SELECT 1 FROM notification_outbox WHERE status = 'PENDING' LIMIT 1"), "푸시", 300)
    sent = [re.findall(r"기록 채널 푸시 tag=(\S+)", server.text()) for server in pair]
    counts = collections.Counter(sent[0] + sent[1])
    return [f"알림 {PUSH_ROWS}건, 서버별 발송 {len(sent[0])}/{len(sent[1])}건, 보낸 알림 {len(counts)}건, "
            f"두 번 보낸 알림 {sum(n > 1 for n in counts.values())}건",
            f"outbox {sql('SELECT status, attempt_count, COUNT(*) FROM notification_outbox GROUP BY 1, 2')}"]


def run_once(db_port, names):
    cron = cron_after(45)
    group = [Server(name, db_port, cron=cron) for name in names]
    [server.ready() for server in group]
    wait_until(executions, "배치 시작", 90)
    wait_until(idle, "배치 끝")
    time.sleep(3)
    return [f"서버 {len(group)}대 실행 {executions()}", *[f"{server.log.name} {dict(errors(server))}" for server in group]]


def start(db_port, base):
    lines = run_once(db_port, ["start-a", "start-b"])
    return [*lines, f"서버 한 대와 다른 값 {differences(base.expected)}"]


class Baseline:
    def __init__(self, db_port):
        self.dump = dump_database()
        self.lines = run_once(db_port, ["baseline"])
        stop_servers()
        self.expected = domain_state()
        self.batch_dump = dump_database(*[row[0] for row in sql("SHOW TABLES LIKE 'BATCH%'")])


def next_tick():
    while time.time() % TICK_SECONDS > 1:
        time.sleep(0.2)


def differences(expected):
    return {name: (expected[name], rows) for name, rows in domain_state().items() if rows != expected[name]}


def rounds(db_port, base, status):
    pair = [Server(f"{status.lower()}-{n}", db_port, cron=f"0/{TICK_SECONDS} * * * * *") for n in "ab"]
    [server.ready() for server in pair]
    lines, overlapped, differed = [], 0, 0
    next_tick()
    time.sleep(TICK_SECONDS - 5)
    offsets = [len(server.text()) for server in pair]
    for number in range(1, ROUNDS + 1):
        wait_until(idle, "배치 끝")
        load(base.dump + base.batch_dump)
        if status == "FAILED":
            sql("UPDATE BATCH_STEP_EXECUTION SET STATUS='FAILED', EXIT_CODE='FAILED';"
                "UPDATE BATCH_JOB_EXECUTION SET STATUS='FAILED', EXIT_CODE='FAILED';")
        time.sleep(1.5)
        next_tick()
        time.sleep(TICK_SECONDS - 7)
        wait_until(idle, "배치 끝")
        new = executions()[1:]
        both = len(new) > 1 and new[1][3] < new[0][4] and new[0][3] < new[1][4]
        difference = differences(base.expected)
        overlapped += both
        differed += bool(difference)
        lines.append(f"{number}회 실행 {len(new)}개, 겹침 {'예' if both else '아니오'}, 서버 한 대와 다른 값 {difference}: {new}")
    return [f"{ROUNDS}회 가운데 실행이 겹친 회 {overlapped}, 결과가 서버 한 대와 다른 회 {differed}", *lines,
            *[f"{server.log.name} {dict(errors(server, offset))}" for server, offset in zip(pair, offsets)]]


def boot(db_port, base):
    first = Server("boot-a", db_port, cron=cron_after(30)).ready()
    holder = subprocess.Popen(mysql_command("--unbuffered"), stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
    holder.stdin.write("LOCK TABLES daily_stat WRITE; SELECT 'locked';\n")
    holder.stdin.flush()
    holder.stdout.readline()
    steps = "SELECT JOB_EXECUTION_ID, STEP_NAME, STATUS FROM BATCH_STEP_EXECUTION ORDER BY STEP_EXECUTION_ID"
    wait_until(lambda: ["STATS", "STARTED"] in [row[1:] for row in sql(steps)], "STATS 시작", 90)
    lines = [f"둘째 서버를 띄우기 전 {executions()}"]
    second = Server("boot-b", db_port, retry_cron=f"0/{TICK_SECONDS} * * * * *").ready()
    lines.append(f"둘째 서버가 뜬 직후 {executions()}")
    wait_until(lambda: len(executions()) > 1, "둘째 실행", 60)
    time.sleep(2)
    lines.append(f"첫 서버가 아직 도는 동안 {executions()} / {sql(steps)}")
    holder.stdin.close()
    holder.wait(10)
    time.sleep(TICK_SECONDS * 2)
    lines.append(f"잠금을 푼 뒤 {executions()} / {sql(steps)}")
    return [*lines, f"서버 한 대와 다른 값 {differences(base.expected)}",
            *[f"{server.log.name} {dict(errors(server))}" for server in (first, second)]]


SCENARIOS = {
    "push": push,
    "start": start,
    "restart": lambda port, base: rounds(port, base, "FAILED"),
    "rerun": lambda port, base: rounds(port, base, "COMPLETED"),
    "boot": boot,
}


def main():
    names = sys.argv[1:] or list(SCENARIOS)
    if set(names) - set(SCENARIOS):
        sys.exit(__doc__)
    OUT.mkdir(parents=True, exist_ok=True)
    subprocess.run(["./gradlew", "-q", "bootJar"], cwd=ROOT / "backend", check=True)
    try:
        db_port = start_mysql()
        Server("seed", db_port).ready()
        stop_servers()
        sql(BATCH_SEED)
        base = Baseline(db_port)
        report("one-server", [*base.lines, f"상태 {base.expected}"])
        for name in names:
            reset(base.dump)
            report(name, SCENARIOS[name](db_port, base))
            stop_servers()
    finally:
        stop_servers()
        subprocess.run(["docker", "rm", "-fv", MYSQL], capture_output=True)


def report(name, lines):
    text = f"== {name}\n" + "\n".join(lines) + "\n"
    print(text, flush=True)
    (OUT / f"{name}.txt").write_text(text)


if __name__ == "__main__":
    main()
