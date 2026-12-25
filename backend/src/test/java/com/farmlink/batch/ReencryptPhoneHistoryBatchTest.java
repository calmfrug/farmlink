package com.farmlink.batch;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.member.dto.WithdrawRequest;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ReencryptPhoneHistoryBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-07-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 6, 30);
  private static final String KEY_1 = keyOf('1');
  private static final String KEY_2 = keyOf('2');
  private static final String KEYS = "1=" + KEY_1 + ",2=" + KEY_2;
  private static final PhoneCipher REAL_CIPHER = new PhoneCipher(KEYS, 2);
  private static final PhoneCipher KEY1_CIPHER = new PhoneCipher("1=" + KEY_1, 1);
  private static final String STORED_V9 = "v9:" + Base64.getEncoder().encodeToString(new byte[41]);
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;
  @Autowired MemberAccountService accountService;
  @Autowired PlatformTransactionManager transactionManager;

  private long memberId;
  private long adminId;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    doAnswer(invocation -> REAL_CIPHER.encrypt((String) invocation.getArgument(0)))
        .when(phoneCipher)
        .encrypt(any());
    doAnswer(invocation -> REAL_CIPHER.decrypt((String) invocation.getArgument(0)))
        .when(phoneCipher)
        .decrypt(any());
    doReturn(REAL_CIPHER.activePrefix()).when(phoneCipher).activePrefix();
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "rph-admin@farm.com", "ADMIN", "ACTIVE");
    memberId = MemberFixture.insert(jdbc, passwordEncoder, "rph-member@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    Mockito.reset(phoneCipher, memberHistoryMapper);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN (?, ?) OR admin_id IN (?, ?)",
        memberId,
        adminId,
        memberId,
        adminId);
    jdbc.update("DELETE FROM member WHERE id IN (?, ?)", memberId, adminId);
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 평문 이력, 키 1 암호문, before나 after 한쪽만 옛 버전인 이력, after만 있는 평문 이력, 활성 버전 이력, null·키 없음·changes NULL 행, When REENCRYPT_HISTORY_PHONE 실행, Then 활성 버전 이력 앞의 다섯은 v2:로 바뀌고 복호화 값이 같으며 나머지는 그대로이고 다시 실행하면 writeCount가 0이다")
  void reencryptsHistoryPhoneValuesAndSkipsOthers() {
    String plainChanges =
        "{\"name\":{\"before\":\"김농부\",\"after\":\"박농부\"},"
            + "\"phone\":{\"before\":\"010-1111-1111\",\"after\":\"010-2222-2222\"}}";
    String oldStoredBefore = KEY1_CIPHER.encrypt("010-3333-3333");
    String oldStoredAfter = KEY1_CIPHER.encrypt("010-4444-4444");
    String oldChanges = phoneChanges(oldStoredBefore, oldStoredAfter);
    String oldBeforeChanges =
        phoneChanges(KEY1_CIPHER.encrypt("010-5555-5555"), REAL_CIPHER.encrypt("010-6666-6666"));
    String oldAfterChanges =
        phoneChanges(REAL_CIPHER.encrypt("010-5555-5555"), KEY1_CIPHER.encrypt("010-6666-6666"));
    String createdChanges = "{\"phone\":{\"after\":\"010-9999-9999\"}}";
    String activeChanges =
        phoneChanges(REAL_CIPHER.encrypt("010-7777-7777"), REAL_CIPHER.encrypt("010-8888-8888"));
    String nullPhoneChanges = phoneChanges(null, null);
    String noPhoneChanges = "{\"gradeCode\":{\"before\":\"SPROUT\",\"after\":\"NORMAL\"}}";
    long plainId = insertHistory(plainChanges);
    long oldId = insertHistory(oldChanges);
    long oldBeforeId = insertHistory(oldBeforeChanges);
    long oldAfterId = insertHistory(oldAfterChanges);
    long createdId = insertHistory(createdChanges);
    long activeId = insertHistory(activeChanges);
    long nullPhoneId = insertHistory(nullPhoneChanges);
    long noPhoneId = insertHistory(noPhoneChanges);
    long nullChangesId = insertNullHistory();

    JobExecution first = runAndWait();

    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    JsonNode plain = JSON.readTree(rawChanges(plainId));
    assertThat(plain.get("name").get("before").asString()).isEqualTo("김농부");
    assertThat(plain.get("name").get("after").asString()).isEqualTo("박농부");
    assertHistoryReencrypted(plain, "010-1111-1111", "010-2222-2222");
    assertHistoryReencrypted(JSON.readTree(rawChanges(oldId)), "010-3333-3333", "010-4444-4444");
    assertHistoryReencrypted(
        JSON.readTree(rawChanges(oldBeforeId)), "010-5555-5555", "010-6666-6666");
    assertHistoryReencrypted(
        JSON.readTree(rawChanges(oldAfterId)), "010-5555-5555", "010-6666-6666");
    JsonNode createdPhone = JSON.readTree(rawChanges(createdId)).get("phone");
    assertThat(createdPhone.propertyNames()).containsExactly("after");
    assertThat(createdPhone.get("after").asString()).startsWith("v2:");
    assertThat(REAL_CIPHER.decrypt(createdPhone.get("after").asString()))
        .isEqualTo("010-9999-9999");
    assertThat(JSON.readTree(rawChanges(activeId))).isEqualTo(JSON.readTree(activeChanges));
    assertThat(JSON.readTree(rawChanges(nullPhoneId))).isEqualTo(JSON.readTree(nullPhoneChanges));
    assertThat(JSON.readTree(rawChanges(noPhoneId))).isEqualTo(JSON.readTree(noPhoneChanges));
    assertThat(rawChanges(nullChangesId)).isNull();
    Map<String, Object> firstStep = historyStep(first.getId());
    assertThat(firstStep)
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 5L)
        .containsEntry("WRITE_COUNT", 5L);

    JobExecution second = runAndWait();

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(historyStep(second.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName(
      "[PRV-01] Given reader가 읽은 뒤 writer 전에 탈퇴가 이력을 지운 회원, When 이력 재암호화, Then phone은 null이 유지되고 writeCount에 들어가지 않는다")
  void concurrentWithdrawClearsHistoryAndIsExcludedFromWriteCount() {
    long historyId = insertHistory(phoneChanges("010-1111-1111", "010-2222-2222"));
    doAnswer(
            invocation -> {
              TransactionTemplate tx = new TransactionTemplate(transactionManager);
              tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
              tx.executeWithoutResult(status ->
                  accountService.withdraw(memberId, new WithdrawRequest(PASSWORD), "127.0.0.1"));
              return realCall(invocation);
            })
        .when(memberHistoryMapper)
        .reencryptPhoneChanges(anyLong(), anyString(), anyString());

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    JsonNode changes = JSON.readTree(rawChanges(historyId));
    assertThat(changes.get("phone").get("before").isNull()).isTrue();
    assertThat(changes.get("phone").get("after").isNull()).isTrue();
    assertThat(historyStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 모르는 버전(v9:)의 phone 이력 행, When REENCRYPT_HISTORY_PHONE 실행, Then Step이 FAILED이고 그 행은 바뀌지 않으며 EXIT_MESSAGE에 저장 값이 없다")
  void unknownVersionFailsHistoryStepWithoutChangingRowOrLeakingValue() {
    String storedChanges = "{\"phone\":{\"after\":\"" + STORED_V9 + "\"}}";
    long historyId = insertHistory(storedChanges);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    Map<String, Object> step = historyStep(execution.getId());
    assertThat(step).containsEntry("STATUS", "FAILED");
    assertThat(JSON.readTree(rawChanges(historyId))).isEqualTo(JSON.readTree(storedChanges));
    assertThat(String.valueOf(step.get("EXIT_MESSAGE")))
        .doesNotContain(STORED_V9)
        .doesNotContain(STORED_V9.substring(3));
  }

  private long insertHistory(String changes) {
    jdbc.update(
        "INSERT INTO member_history (member_id, admin_id, action, changes, reason, created_at)"
            + " VALUES (?, ?, 'UPDATE', ?, '이력 사유', '2026-12-01 09:00:00')",
        memberId,
        adminId,
        changes);
    return jdbc.queryForObject(
        "SELECT MAX(id) FROM member_history WHERE member_id = ?", Long.class, memberId);
  }

  private long insertNullHistory() {
    jdbc.update(
        "INSERT INTO member_history (member_id, admin_id, action, changes, reason, created_at)"
            + " VALUES (?, ?, 'UPDATE', NULL, '이력 사유', '2026-12-01 09:00:00')",
        memberId,
        adminId);
    return jdbc.queryForObject(
        "SELECT MAX(id) FROM member_history WHERE member_id = ?", Long.class, memberId);
  }

  private String rawChanges(long historyId) {
    return jdbc.queryForObject(
        "SELECT changes FROM member_history WHERE id = ?", String.class, historyId);
  }

  private static String phoneChanges(String before, String after) {
    return "{\"phone\":{\"before\":" + quote(before) + ",\"after\":" + quote(after) + "}}";
  }

  private static String quote(String value) {
    return value == null ? "null" : "\"" + value + "\"";
  }

  private void assertHistoryReencrypted(JsonNode changes, String before, String after) {
    String storedBefore = changes.get("phone").get("before").asString();
    String storedAfter = changes.get("phone").get("after").asString();
    assertThat(storedBefore).startsWith("v2:").doesNotContain(before);
    assertThat(storedAfter).startsWith("v2:").doesNotContain(after);
    assertThat(REAL_CIPHER.decrypt(storedBefore)).isEqualTo(before);
    assertThat(REAL_CIPHER.decrypt(storedAfter)).isEqualTo(after);
  }

  private JobExecution runAndWait() {
    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    return jobRepository.getJobExecution(item.id());
  }

  private Map<String, Object> historyStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT, EXIT_MESSAGE FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'REENCRYPT_HISTORY_PHONE'",
        executionId);
  }

  private static Object realCall(InvocationOnMock invocation) throws Throwable {
    return Mockito.mockingDetails(invocation.getMock())
        .getMockCreationSettings()
        .getDefaultAnswer()
        .answer(invocation);
  }

  private static String keyOf(char value) {
    return Base64.getEncoder()
        .encodeToString(String.valueOf(value).repeat(32).getBytes(StandardCharsets.UTF_8));
  }
}
