package com.farmlink.deploy;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class BackupScriptTest {

  private static final Path DEPLOY = Path.of("..", "deploy").toAbsolutePath().normalize();
  private static final String FAKE_DOCKER =
      """
      #!/usr/bin/env bash
      args="$*"
      echo "${args#*docker-compose.prod.yml }" >> "$FAKE_LOG"
      case "$args" in
        *information_schema*) echo "${FAKE_TABLES:-0}" ;;
        *mysqldump*)
          echo "dump"
          while [ -n "${FAKE_HOLD:-}" ] && [ ! -e "$FAKE_HOLD" ]; do sleep 0.05; done ;;
        *"--wait backend"*) [ ! -e "$BACKUP_DIR/.partial" ] || echo "partial left" >> "$FAKE_LOG" ;;
        *"czf -"*) [ -n "${FAKE_BROKEN:-}" ] && echo "photos" || echo "photos" | gzip ;;
        *"exec mysql "* | *"xzf -"*) cat > /dev/null ;;
      esac
      [ -z "${FAKE_FAIL:-}" ] || [[ "$args" != *"$FAKE_FAIL"* ]] || exit "${FAKE_STATUS:-1}"
      """;

  private static final String PING_URL = "https://ping.example/secret-id";
  private static final String FAKE_CURL =
      """
      #!/usr/bin/env bash
      { echo "args $*"; cat; } >> "$FAKE_CURL_LOG"
      echo "curl: failed https://ping.example/secret-id" >&2
      exit "${FAKE_CURL_STATUS:-0}"
      """;

  @TempDir private Path temp;
  private Path bin;
  private Path log;
  private Path backups;
  private Path curlLog;

  @BeforeEach
  void setUp() throws IOException {
    bin = Files.createDirectory(temp.resolve("bin"));
    log = Files.createFile(temp.resolve("docker.log"));
    backups = Files.createDirectory(temp.resolve("backups"));
    curlLog = Files.createFile(temp.resolve("curl.log"));
    fakeCommand("docker", FAKE_DOCKER);
    fakeCommand("curl", FAKE_CURL);
    fakeCommand("flock", "#!/usr/bin/env bash\nexit \"${FAKE_LOCKED:-0}\"\n");
  }

  @Test
  @DisplayName("백업하면 날짜가 붙은 폴더에 DB와 사진이 남고 멈춘 backend를 다시 띄운다")
  void backupKeepsBothFilesAndStartsBackend() throws Exception {
    assertThat(backup(Map.of())).isZero();

    List<Path> saved = savedBackups();
    assertThat(saved).hasSize(1);
    assertThat(saved.getFirst().getFileName().toString()).matches("\\d{8}-\\d{6}");
    assertThat(unzip(saved.getFirst().resolve("db.sql.gz"))).isEqualTo("dump\n");
    assertThat(unzip(saved.getFirst().resolve("uploads.tar.gz"))).isEqualTo("photos\n");
    List<String> calls = Files.readAllLines(log);
    assertThat(calls.getFirst()).isEqualTo("stop backend");
    assertThat(calls.getLast())
        .isEqualTo("up -d --no-build --no-deps --no-recreate --wait backend");
  }

  @ParameterizedTest
  @ValueSource(strings = {"stop backend", "mysqldump", "czf -"})
  @DisplayName("백업이 도중에 실패하면 0이 아닌 값으로 끝나고 지난 백업이 남으며 backend를 다시 띄운다")
  void failedBackupKeepsPreviousBackup(String failing) throws Exception {
    Path previous = previousBackup("20261224-041700");

    assertThat(backup(Map.of("FAKE_FAIL", failing, "BACKUP_KEEP", "1"))).isNotZero();

    assertThat(savedBackups()).containsExactly(previous);
    assertThat(previous.resolve("db.sql.gz")).hasContent("previous");
    assertThat(backups.resolve(".partial")).doesNotExist();
    assertThat(Files.readAllLines(log).getLast()).startsWith("up -d").endsWith("backend");
  }

  @Test
  @DisplayName("사진 백업이 깨졌으면 0으로 끝난 명령의 결과라도 이름을 붙이지 않고 지난 백업을 남긴다")
  void brokenArchiveIsNotKept() throws Exception {
    Path previous = previousBackup("20261224-041700");

    assertThat(backup(Map.of("FAKE_BROKEN", "1", "BACKUP_KEEP", "1"))).isNotZero();

    assertThat(savedBackups()).containsExactly(previous);
  }

  @Test
  @DisplayName("백업 도중 종료 신호를 받으면 143으로 끝나고 지난 백업이 남으며 backend를 다시 띄운다")
  void terminatedBackupStartsBackend() throws Exception {
    Path previous = previousBackup("20261224-041700");
    Path release = temp.resolve("release");
    Process process =
        start(Map.of("FAKE_HOLD", release.toString()), DEPLOY.resolve("backup.sh").toString());
    while (process.isAlive() && !Files.readString(log).contains("mysqldump")) {
      Thread.sleep(20);
    }

    process.destroy();
    Files.createFile(release);

    assertThat(process.waitFor()).isEqualTo(143);
    assertThat(savedBackups()).containsExactly(previous);
    assertThat(Files.readAllLines(log).reversed())
        .startsWith("up -d --no-build --no-deps --no-recreate --wait backend", "stop backend");
  }

  @Test
  @DisplayName("서버 시계가 뒤로 가서 새 백업이 가장 오래된 이름이 돼도 새 백업은 지우지 않는다")
  void newBackupSurvivesClockChange() throws Exception {
    Path later = previousBackup("20991231-000000");

    assertThat(backup(Map.of("BACKUP_KEEP", "1"))).isZero();

    assertThat(savedBackups()).hasSize(2).contains(later);
  }

  @Test
  @DisplayName("백업 위치가 상대경로면 backend를 건드리지 않고 실패한다")
  void relativeDirectoryIsRejected() throws Exception {
    Path copy = Files.createDirectories(temp.resolve("app/deploy")).resolve("backup.sh");
    Files.copy(DEPLOY.resolve("backup.sh"), copy, StandardCopyOption.COPY_ATTRIBUTES);

    assertThat(run(Map.of("BACKUP_DIR", "relative-backup"), copy.toString())).isNotZero();

    assertThat(log).isEmptyFile();
    assertThat(temp.resolve("app/relative-backup")).doesNotExist();
  }

  @Test
  @DisplayName("backend가 다시 뜨지 않으면 새 백업은 남기고 0이 아닌 값으로 끝난다")
  void backendStartFailureIsReported() throws Exception {
    assertThat(backup(Map.of("FAKE_FAIL", "--wait backend"))).isNotZero();

    assertThat(savedBackups()).hasSize(1);
  }

  @Test
  @DisplayName("성공하면 최근 백업만 정한 개수만큼 남기고 다른 이름의 파일은 지우지 않는다")
  void oldBackupsAreRemovedAfterSuccess() throws Exception {
    previousBackup("20261221-041700");
    previousBackup("20261222-041700");
    Path kept = previousBackup("20261223-041700");
    Path renamed = previousBackup("20261220-041700-keep");
    Path other = Files.writeString(backups.resolve("db.sql.gz"), "other");

    assertThat(backup(Map.of("BACKUP_KEEP", "2"))).isZero();

    assertThat(savedBackups()).hasSize(3).contains(kept, renamed);
    assertThat(other).exists();
  }

  @Test
  @DisplayName("다른 백업이 돌고 있으면 backend를 건드리지 않고 실패한다")
  void concurrentBackupIsRejected() throws Exception {
    assertThat(backup(Map.of("FAKE_LOCKED", "1"))).isNotZero();

    assertThat(log).isEmptyFile();
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-1", "all"})
  @DisplayName("남길 개수가 1 이상의 정수가 아니면 backend를 건드리지 않고 실패한다")
  void invalidKeepIsRejected(String keep) throws Exception {
    assertThat(backup(Map.of("BACKUP_KEEP", keep))).isNotZero();

    assertThat(log).isEmptyFile();
  }

  @Test
  @DisplayName("복구는 backend를 멈추고 DB와 사진을 차례로 되살린 뒤 backend와 nginx를 띄운다")
  void restoreRunsInOrder() throws Exception {
    assertThat(restore(validBackup(), Map.of())).isZero();

    List<String> calls = Files.readAllLines(log);
    assertThat(calls).hasSize(6);
    assertThat(calls.get(0)).isEqualTo("up -d --no-build --no-recreate --wait mysql");
    assertThat(calls.get(1)).contains("information_schema");
    assertThat(calls.get(2)).isEqualTo("stop backend");
    assertThat(calls.get(3)).contains("exec mysql -uroot");
    assertThat(calls.get(4)).contains("xzf -");
    assertThat(calls.get(5)).isEqualTo("up -d --no-build --no-deps --wait backend nginx");
  }

  @ParameterizedTest
  @ValueSource(strings = {"exec mysql -uroot \"$MYSQL_DATABASE\"", "xzf -"})
  @DisplayName("복구가 도중에 실패하면 0이 아닌 값으로 끝나고 backend를 띄우지 않는다")
  void failedRestoreDoesNotStartBackend(String failing) throws Exception {
    assertThat(restore(validBackup(), Map.of("FAKE_FAIL", failing))).isNotZero();

    assertThat(Files.readAllLines(log).getLast()).contains(failing);
  }

  @Test
  @DisplayName("DB에 테이블이 있으면 backend를 멈추지 않고 복구를 거절한다")
  void restoreRejectsNonEmptyDatabase() throws Exception {
    assertThat(restore(validBackup(), Map.of("FAKE_TABLES", "31"))).isNotZero();

    assertThat(Files.readAllLines(log).getLast()).contains("information_schema");
  }

  @ParameterizedTest
  @ValueSource(strings = {"db.sql.gz", "uploads.tar.gz"})
  @DisplayName("백업 파일이 깨졌으면 아무 컨테이너도 건드리지 않고 복구를 거절한다")
  void restoreRejectsBrokenBackup(String broken) throws Exception {
    Path backup = validBackup();
    Files.writeString(backup.resolve(broken), "broken");

    assertThat(restore(backup, Map.of())).isNotZero();

    assertThat(log).isEmptyFile();
  }

  @Test
  @DisplayName("백업 폴더가 없으면 아무 컨테이너도 건드리지 않고 이유를 알린다")
  void restoreRejectsMissingBackup() throws Exception {
    assertThat(restore(backups.resolve("none/missing"), Map.of())).isNotZero();

    assertThat(log).isEmptyFile();
    assertThat(temp.resolve("output.txt")).content().contains("백업 폴더가 없다");
  }

  @Test
  @DisplayName("--online 백업은 backend를 멈추거나 띄우지 않고 DB와 사진을 남긴다")
  void onlineBackupKeepsBackendRunning() throws Exception {
    assertThat(onlineBackup(Map.of())).isZero();

    Path saved = dailyBackups().getFirst();
    assertThat(unzip(saved.resolve("db.sql.gz"))).isEqualTo("dump\n");
    assertThat(unzip(saved.resolve("uploads.tar.gz"))).isEqualTo("photos\n");
    assertThat(Files.readAllLines(log))
        .hasSize(2)
        .noneMatch(call -> call.startsWith("stop") || call.startsWith("up"));
  }

  @Test
  @DisplayName("--online 백업은 읽는 동안 사진이 바뀌어 tar가 1로 끝나도 남긴다")
  void onlineBackupAcceptsChangedPhotos() throws Exception {
    assertThat(onlineBackup(Map.of("FAKE_FAIL", "czf -"))).isZero();

    assertThat(dailyBackups()).hasSize(1);
  }

  @ParameterizedTest
  @CsvSource({"mysqldump, 1, ''", "czf -, 2, ''", "czf -, 1, 1"})
  @DisplayName("--online 백업이 DB나 사진을 담지 못하면 0이 아닌 값으로 끝나고 지난 백업이 남는다")
  void failedOnlineBackupKeepsPreviousBackup(String failing, String status, String broken)
      throws Exception {
    Path previous = previousBackup("daily/20261224-044000");

    assertThat(
            onlineBackup(
                Map.of(
                    "FAKE_FAIL", failing,
                    "FAKE_STATUS", status,
                    "FAKE_BROKEN", broken,
                    "BACKUP_KEEP", "1")))
        .isNotZero();

    assertThat(dailyBackups()).containsExactly(previous);
    assertThat(backups.resolve("daily/.partial")).doesNotExist();
  }

  @Test
  @DisplayName("--online 백업은 BACKUP_DIR 아래 daily에 쌓여 배포 전 백업을 지우지 않는다")
  void onlineBackupKeepsDeployBackups() throws Exception {
    Path deployBackup = previousBackup("20261224-041700");
    Files.createDirectories(backups.resolve("daily/20261223-044000"));

    assertThat(onlineBackup(Map.of("BACKUP_KEEP", "1"))).isZero();

    assertThat(deployBackup).exists();
    assertThat(dailyBackups()).hasSize(1).noneMatch(path -> path.endsWith("20261223-044000"));
  }

  @Test
  @DisplayName("--online 백업과 배포 전 백업은 같은 잠금 파일을 쓴다")
  void bothModesShareLock() throws Exception {
    assertThat(onlineBackup(Map.of())).isZero();

    assertThat(backups.resolve(".lock")).exists();
    assertThat(backups.resolve("daily/.lock")).doesNotExist();
  }

  @Test
  @DisplayName("--online 백업이 성공하면 신호를 한 번 보내고 주소는 명령 인자와 출력에 남기지 않는다")
  void onlineBackupSendsSignal() throws Exception {
    assertThat(onlineBackup(Map.of("BACKUP_PING_URL", PING_URL))).isZero();

    List<String> calls = Files.readAllLines(curlLog);
    assertThat(calls).hasSize(2);
    assertThat(calls.getFirst()).isEqualTo("args --config - -fsS -o /dev/null -m 10 -A ping");
    assertThat(calls.getLast()).isEqualTo("url = \"" + PING_URL + "\"");
    assertThat(temp.resolve("output.txt")).content().doesNotContain("ping.example");
  }

  @ParameterizedTest
  @ValueSource(strings = {"BACKUP_PING_URL=%s", "BACKUP_PING_URL='%s'"})
  @DisplayName("환경 변수가 없으면 deploy/prod.env의 신호 주소를 읽는다")
  void signalUrlComesFromProdEnv(String line) throws Exception {
    Path copy = Files.createDirectories(temp.resolve("app/deploy")).resolve("backup.sh");
    Files.copy(DEPLOY.resolve("backup.sh"), copy, StandardCopyOption.COPY_ATTRIBUTES);
    Files.writeString(
        copy.resolveSibling("prod.env"), "DB_NAME=farmlink\n" + line.formatted(PING_URL) + "\n");

    assertThat(run(Map.of(), "env", "-u", "BACKUP_PING_URL", copy.toString(), "--online")).isZero();

    assertThat(Files.readAllLines(curlLog)).contains("url = \"" + PING_URL + "\"");
  }

  @Test
  @DisplayName("신호를 보내지 못해도 --online 백업은 0으로 끝나고 주소 없이 알린다")
  void failedSignalKeepsBackup() throws Exception {
    assertThat(onlineBackup(Map.of("BACKUP_PING_URL", PING_URL, "FAKE_CURL_STATUS", "6"))).isZero();

    assertThat(dailyBackups()).hasSize(1);
    assertThat(temp.resolve("output.txt"))
        .content()
        .contains("성공 신호를 보내지 못했다(종료 코드 6)")
        .doesNotContain("ping.example");
  }

  @Test
  @DisplayName("--online 백업이 실패했거나 주소가 비었거나 배포 전 백업이면 신호를 보내지 않는다")
  void signalIsSentOnlyForOnlineSuccess() throws Exception {
    assertThat(onlineBackup(Map.of("BACKUP_PING_URL", PING_URL, "FAKE_FAIL", "mysqldump")))
        .isNotZero();
    assertThat(onlineBackup(Map.of())).isZero();
    assertThat(backup(Map.of("BACKUP_PING_URL", PING_URL))).isZero();

    assertThat(curlLog).isEmptyFile();
  }

  @Test
  @DisplayName("모르는 인자를 주면 아무 컨테이너도 건드리지 않고 실패한다")
  void unknownArgumentIsRejected() throws Exception {
    assertThat(run(Map.of(), DEPLOY.resolve("backup.sh").toString(), "--onlin")).isNotZero();

    assertThat(log).isEmptyFile();
  }

  private int onlineBackup(Map<String, String> env) throws Exception {
    return run(env, DEPLOY.resolve("backup.sh").toString(), "--online");
  }

  private int backup(Map<String, String> env) throws Exception {
    return run(env, DEPLOY.resolve("backup.sh").toString());
  }

  private int restore(Path backup, Map<String, String> env) throws Exception {
    return run(env, DEPLOY.resolve("restore.sh").toString(), backup.toString());
  }

  private int run(Map<String, String> env, String... command) throws Exception {
    return start(env, command).waitFor();
  }

  private Process start(Map<String, String> env, String... command) throws IOException {
    ProcessBuilder builder =
        new ProcessBuilder(command)
            .redirectErrorStream(true)
            .redirectOutput(temp.resolve("output.txt").toFile());
    builder.environment().put("PATH", bin + ":" + System.getenv("PATH"));
    builder.environment().put("FAKE_LOG", log.toString());
    builder.environment().put("BACKUP_DIR", backups.toString());
    builder.environment().put("FAKE_CURL_LOG", curlLog.toString());
    builder.environment().put("BACKUP_PING_URL", "");
    builder.environment().putAll(env);
    return builder.start();
  }

  private void fakeCommand(String name, String script) throws IOException {
    assertThat(Files.writeString(bin.resolve(name), script).toFile().setExecutable(true)).isTrue();
  }

  private Path previousBackup(String name) throws IOException {
    Path directory = Files.createDirectories(backups.resolve(name));
    Files.writeString(directory.resolve("db.sql.gz"), "previous");
    return directory;
  }

  private Path validBackup() throws IOException {
    Path directory = Files.createDirectory(backups.resolve("20261224-041700"));
    for (String name : List.of("db.sql.gz", "uploads.tar.gz")) {
      try (GZIPOutputStream out =
          new GZIPOutputStream(Files.newOutputStream(directory.resolve(name)))) {
        out.write("data".getBytes());
      }
    }
    return directory;
  }

  private List<Path> savedBackups() throws IOException {
    return backupsIn(backups);
  }

  private List<Path> dailyBackups() throws IOException {
    return backupsIn(backups.resolve("daily"));
  }

  private static List<Path> backupsIn(Path directory) throws IOException {
    try (Stream<Path> paths = Files.list(directory)) {
      return paths
          .filter(Files::isDirectory)
          .filter(path -> !path.getFileName().toString().startsWith("."))
          .sorted()
          .toList();
    }
  }

  private static String unzip(Path file) throws IOException {
    try (GZIPInputStream in =
        new GZIPInputStream(new ByteArrayInputStream(Files.readAllBytes(file)))) {
      return new String(in.readAllBytes());
    }
  }
}
