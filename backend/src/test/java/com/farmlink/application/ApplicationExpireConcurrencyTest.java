package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationExpireConcurrencyTest extends IntegrationTestBase {

  private static final LocalDateTime LONG_AGO = LocalDateTime.of(2020, 1, 1, 9, 0);
  private static final LocalDate FUTURE = LocalDate.of(2031, 6, 1);
  private static final long WAIT_SECONDS = 30;

  @Autowired ApplicationService applicationService;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired MemberAdminService memberAdminService;
  @Autowired PasswordEncoder encoder;

  private long poster;
  private long worker;
  private long admin;

  @BeforeEach
  void setUp() {
    DeadlockWatch.clear();
    poster = MemberFixture.insert(jdbc, encoder, "aec-poster@farm.com", "USER", "ACTIVE");
    worker = MemberFixture.insert(jdbc, encoder, "aec-worker@farm.com", "USER", "ACTIVE");
    admin = MemberFixture.insert(jdbc, encoder, "aec-admin@farm.com", "ADMIN", "ACTIVE");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'aec-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'aec-%@farm.com'");
  }

  @RepeatedTest(10)
  @DisplayName(
      "[APP-07] 한 작업자의 응답 기한이 지난 APPLIED 지원 둘이 지원 id와 공고 id 순서가 엇갈린 두 공고에 있을 때 배치의 expireUnanswered와 그 작업자의 정지(MemberAdminService.suspend)를 동시에 실행해도 교착 없이 끝나고 두 지원은 CANCELED(SYSTEM)이며 APPLICATION_EXPIRED는 배치가 취소한 지원 수만큼만 있다")
  void expireAndSuspendDoNotDeadlock() throws Exception {
    long lowJob = job();
    long highJob = job();
    long onHighJob = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED", LONG_AGO);
    long onLowJob = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED", LONG_AGO);
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CyclicBarrier start = new CyclicBarrier(2);
    AtomicInteger expired = new AtomicInteger();

    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> batch =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(() -> {
              expired.set(tx.execute(s -> applicationService.expireUnanswered(LocalDate.now())));
              return null;
            });
          });
      Future<String> suspend =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(
                () -> memberAdminService.suspend(worker, new ReasonRequest("정지 사유입니다."), admin));
          });
      assertThat(batch.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo("OK");
      assertThat(suspend.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo("OK");
    }

    DeadlockWatch.failIfAny();
    for (long id : List.of(onHighJob, onLowJob)) {
      assertThat(
              jdbc.queryForMap("SELECT status, canceled_by FROM job_application WHERE id = ?", id))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'APPLICATION_EXPIRED'",
                Integer.class))
        .isEqualTo(expired.get());
  }

  @RepeatedTest(10)
  @DisplayName(
      "[APP-07] 같은 APPLIED 지원에 배치의 취소와 구인자의 수락을 동시에 보내면 교착 없이 지원은 ACCEPTED 또는 CANCELED(SYSTEM) 하나이고 ACCEPTED이면 날짜의 accepted_count가 1 늘고 CANCELED이면 늘지 않는다")
  void expireAndAcceptEndInOneState() throws Exception {
    long job = job();
    long application = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", LONG_AGO);
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CyclicBarrier start = new CyclicBarrier(2);

    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> batch =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(
                () -> tx.execute(s -> applicationService.expireUnanswered(LocalDate.now())));
          });
      Future<String> accept =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(() -> applicationService.accept(application, poster));
          });
      assertThat(batch.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo("OK");
      accept.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    DeadlockWatch.failIfAny();
    String status =
        jdbc.queryForObject(
            "SELECT status FROM job_application WHERE id = ?", String.class, application);
    assertThat(status).isIn("ACCEPTED", "CANCELED");
    assertThat(JobFixture.acceptedCount(jdbc, job)).isEqualTo("ACCEPTED".equals(status) ? 1 : 0);
    assertThat(
            jdbc.queryForObject(
                "SELECT canceled_by FROM job_application WHERE id = ?", String.class, application))
        .isEqualTo("CANCELED".equals(status) ? "SYSTEM" : null);
  }

  private long job() {
    return JobFixture.insert(
        jdbc, poster, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(FUTURE));
  }
}
