package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.seeker.service.JobOfferService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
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
import org.mockito.Mockito;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;

class CloseRecruitingOfferBatchTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  private long poster;
  private long worker;
  private long seekerPost;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(NOW).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "cro-poster@farm.com", "USER", "ACTIVE");
    worker = MemberFixture.insert(jdbc, passwordEncoder, "cro-worker@farm.com", "USER", "ACTIVE");
    seekerPost =
        SeekerPostFixture.insert(
            jdbc, worker, "OPEN", CREATED_AT, List.of(LocalDate.of(2031, 4, 10)));
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(spiedJobOfferService());
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM job_offer");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'cro-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-26) 첫 작업일이 targetDate인 공고의 OFFERED 제안만 배치 뒤 CANCELED(SYSTEM)이고 같은 targetDate로 다시 실행해도 결과가 같다")
  void cancelsOfferedOfStartedJobsOnly() {
    long starting = job(TARGET);
    long tomorrow = job(TARGET.plusDays(1));
    long startingOffer = offer(starting);
    long tomorrowOffer = offer(tomorrow);

    JobExecution first = runAndWait();
    JobExecution second = runAndWait();

    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(offerRow(startingOffer))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM")
        .containsEntry("canceled_at", CANCELED_AT);
    assertThat(offerRow(tomorrowOffer)).containsEntry("status", "OFFERED");
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-26) 마감할 공고 2건, 취소할 APPLIED 지원 1건, 취소할 OFFERED 제안 2건이면 CLOSE_RECRUITING의 readCount와 writeCount가 모두 5다")
  void closeRecruitingCountsCanceledOffers() {
    long starting = job(TARGET);
    long overdue = job(TARGET.minusDays(1));
    long tomorrow = job(TARGET.plusDays(1));
    ApplicationFixture.insert(jdbc, starting, worker, "APPLIED");
    offer(starting);
    offer(overdue);
    offer(tomorrow);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForMap(
                "SELECT READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
                    + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'CLOSE_RECRUITING'",
                execution.getId()))
        .containsEntry("READ_COUNT", 5L)
        .containsEntry("WRITE_COUNT", 5L);
  }

  @Test
  @DisplayName("[BAT-01] 제안 취소가 실패하면 같은 Step의 공고 마감과 APPLIED 취소도 롤백되고 Step이 FAILED다")
  void offerCancelFailureRollsBackStep() {
    long starting = job(TARGET);
    long applied = ApplicationFixture.insert(jdbc, starting, worker, "APPLIED");
    long offerId = offer(job(TARGET));
    doThrow(new IllegalStateException("E-26 취소 실패"))
        .when(spiedJobOfferService())
        .cancelOfferedOfStartedJobs(any());

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(
            jdbc.queryForObject(
                "SELECT STATUS FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID = ? AND STEP_NAME"
                    + " = 'CLOSE_RECRUITING'",
                String.class,
                execution.getId()))
        .isEqualTo("FAILED");
    assertThat(
            jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, starting))
        .isEqualTo("OPEN");
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applied))
        .isEqualTo("APPLIED");
    assertThat(offerRow(offerId)).containsEntry("status", "OFFERED");
  }

  private JobOfferService spiedJobOfferService() {
    return AopTestUtils.getUltimateTargetObject(jobOfferService);
  }

  private long job(LocalDate firstWorkDate) {
    return JobFixture.insert(
        jdbc, poster, "OPEN", CREATED_AT, List.of(firstWorkDate, TARGET.plusDays(2)));
  }

  private long offer(long jobId) {
    return JobOfferFixture.insert(jdbc, jobId, seekerPost, poster, worker, "OFFERED");
  }

  private Map<String, Object> offerRow(long id) {
    return jdbc.queryForMap(
        "SELECT status, canceled_by, canceled_at FROM job_offer WHERE id = ?", id);
  }

  private JobExecution runAndWait() {
    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    return jobRepository.getJobExecution(item.id());
  }
}
