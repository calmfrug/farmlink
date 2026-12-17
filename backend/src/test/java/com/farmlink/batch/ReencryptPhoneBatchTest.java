package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.common.dto.PatchField;
import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.member.dto.UpdateMemberRequest;
import com.farmlink.member.service.MemberService;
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

class ReencryptPhoneBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-07-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 6, 30);
  private static final String KEY_1 = keyOf('1');
  private static final String KEY_2 = keyOf('2');
  private static final String KEYS = "1=" + KEY_1 + ",2=" + KEY_2;
  private static final PhoneCipher REAL_CIPHER = new PhoneCipher(KEYS, 2);
  private static final PhoneCipher KEY1_CIPHER = new PhoneCipher("1=" + KEY_1, 1);
  private static final String STORED_V9 = "v9:" + Base64.getEncoder().encodeToString(new byte[41]);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;
  @Autowired MemberService memberService;
  @Autowired PlatformTransactionManager transactionManager;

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
  }

  @AfterEach
  void tearDown() {
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    Mockito.reset(phoneCipher, memberMapper);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM member WHERE email LIKE 'rpb-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 평문 행 2건, 키 1 암호문 행, 활성 버전 2의 암호문 행, phone NULL 행, When REENCRYPT_PHONE 실행, Then 앞의 셋은 v2:로 시작하고 복호화 값이 처음과 같으며 활성 버전 행과 NULL 행은 바뀌지 않는다")
  void reencryptsPlainAndOldVersionButKeepsActiveAndNull() {
    long plain1 = insertMember("rpb-plain1", "010-1111-1111");
    long plain2 = insertMember("rpb-plain2", "010-2222-2222");
    String oldStored = KEY1_CIPHER.encrypt("010-3333-3333");
    long oldVersion = insertMember("rpb-old", oldStored);
    String activeStored = REAL_CIPHER.encrypt("010-4444-4444");
    long active = insertMember("rpb-active", activeStored);
    long nullPhone = insertMember("rpb-null", null);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertReencrypted(plain1, "010-1111-1111");
    assertReencrypted(plain2, "010-2222-2222");
    assertReencrypted(oldVersion, "010-3333-3333");
    assertThat(storedPhone(active)).isEqualTo(activeStored);
    assertThat(storedPhone(nullPhone)).isNull();
    assertThat(reencryptStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 3L)
        .containsEntry("WRITE_COUNT", 3L);
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 1,001건의 평문 행, When 같은 targetDate로 두 번 실행, Then 첫 실행에 모두 v2:가 되고 두 번째 실행의 writeCount는 0이다")
  void reencrypts1001RowsAndSecondRunWritesZero() {
    MemberFixture.insertMany(jdbc, "rpb-bulk", 1_001, "ACTIVE");

    JobExecution first = runAndWait();

    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE email LIKE 'rpb-bulk%@farm.com'"
                    + " AND phone NOT LIKE 'v2:%'",
                Long.class))
        .isZero();
    assertThat(reencryptStep(first.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 1_001L)
        .containsEntry("WRITE_COUNT", 1_001L);

    JobExecution second = runAndWait();

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(reencryptStep(second.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName(
      "[PRV-01] Given reader가 읽은 뒤 writer 전에 본인이 전화번호를 바꾼 회원, When 재암호화, Then 그 회원의 새 값은 덮어써지지 않고 writeCount에 들어가지 않는다")
  void concurrentSelfUpdateIsNotOverwrittenAndExcludedFromWriteCount() {
    long memberId = insertMember("rpb-concurrent", "010-1111-1111");
    String newPhone = "010-9999-9999";
    doAnswer(
            invocation -> {
              TransactionTemplate tx = new TransactionTemplate(transactionManager);
              tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
              tx.executeWithoutResult(status ->
                  memberService.updateMe(
                      memberId,
                      new UpdateMemberRequest(
                          PatchField.absent(), PatchField.of(newPhone), PatchField.absent())));
              return realCall(invocation);
            })
        .when(memberMapper)
        .reencryptPhone(anyLong(), anyString(), anyString());

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    String stored = storedPhone(memberId);
    assertThat(stored).startsWith("v2:").doesNotContain(newPhone);
    assertThat(REAL_CIPHER.decrypt(stored)).isEqualTo(newPhone);
    assertThat(reencryptStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 목록에 없는 버전(v9:)의 암호문 행, When REENCRYPT_PHONE 실행, Then Step이 FAILED이고 그 행은 바뀌지 않으며 EXIT_MESSAGE에 저장 값이 없다")
  void unknownVersionFailsStepWithoutChangingRowOrLeakingValue() {
    long memberId = insertMember("rpb-v9", STORED_V9);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    Map<String, Object> step = reencryptStep(execution.getId());
    assertThat(step).containsEntry("STATUS", "FAILED");
    assertThat(storedPhone(memberId)).isEqualTo(STORED_V9);
    assertThat(String.valueOf(step.get("EXIT_MESSAGE")))
        .doesNotContain(STORED_V9)
        .doesNotContain(STORED_V9.substring(3));
  }

  private long insertMember(String prefix, String storedPhone) {
    long id = MemberFixture.insert(jdbc, passwordEncoder, prefix + "@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET phone = ? WHERE id = ?", storedPhone, id);
    return id;
  }

  private String storedPhone(long memberId) {
    return jdbc.queryForObject("SELECT phone FROM member WHERE id = ?", String.class, memberId);
  }

  private void assertReencrypted(long memberId, String plain) {
    String stored = storedPhone(memberId);
    assertThat(stored).startsWith("v2:").doesNotContain(plain);
    assertThat(REAL_CIPHER.decrypt(stored)).isEqualTo(plain);
  }

  private JobExecution runAndWait() {
    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    return jobRepository.getJobExecution(item.id());
  }

  private Map<String, Object> reencryptStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT, EXIT_MESSAGE FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'REENCRYPT_PHONE'",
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
