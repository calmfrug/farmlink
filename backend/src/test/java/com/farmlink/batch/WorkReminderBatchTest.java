package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class WorkReminderBatchTest extends SpyBeansIntegrationTestBase {

  private static final Instant FIXED = Instant.parse("2031-03-31T15:10:00Z");
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 2);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED).when(clock).instant();
  }

  @AfterEach
  void tearDown() {
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'wrb-%@farm.com'");
  }

  @Test
  @DisplayName("[BAT-01] 일 배치 Job을 실행해 끝나면 Step 목록에 REMIND_WORK가 있고 상태 COMPLETED이며 처리 건수가 만든 알림 수다")
  void remindWorkStepRunsAndCountsCreatedNotifications() {
    long poster =
        MemberFixture.insert(jdbc, passwordEncoder, "wrb-poster@farm.com", "USER", "ACTIVE");
    long worker =
        MemberFixture.insert(jdbc, passwordEncoder, "wrb-worker@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");

    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .contains("REMIND_WORK", "COLLECT_WEATHER");
    assertThat(remindWorkStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WORK_REMINDER' AND member_id = ?",
                Integer.class,
                worker))
        .isEqualTo(1);
  }

  private Map<String, Object> remindWorkStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'REMIND_WORK'",
        executionId);
  }
}
