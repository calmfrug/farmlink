package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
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
  private static final int CHUNK_SIZE = 50;

  @Autowired ApplicationService applicationService;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired MemberAdminService memberAdminService;
  @Autowired ReportService reportService;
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
    jdbc.update("UPDATE report SET block_id = NULL");
    jdbc.update("DELETE FROM member_block");
    jdbc.update("DELETE FROM report");
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN (SELECT id FROM member"
            + " WHERE email LIKE 'aec-%@farm.com' OR email LIKE 'withdrawn\\_%@deleted.local')"
            + " OR admin_id IN (SELECT id FROM member WHERE email LIKE 'aec-%@farm.com')");
    jdbc.update(
        "DELETE FROM member WHERE email LIKE 'aec-%@farm.com'"
            + " OR email LIKE 'withdrawn\\_%@deleted.local'");
  }

  @RepeatedTest(10)
  @DisplayName(
      "[APP-07] 한 작업자의 응답 기한이 지난 APPLIED 지원 둘이 지원 id와 공고 id 순서가 엇갈린 두 공고에 있을 때 배치의 expireUnanswered와 그 작업자의 정지(MemberAdminService.suspend)를 동시에 실행해도 교착 없이 끝나고 두 지원은 CANCELED(SYSTEM)이며 APPLICATION_EXPIRED는 배치가 취소한 지원 수만큼만 있다")
  void expireAndSuspendDoNotDeadlock() throws Exception {
    long lowJob = job();
    long highJob = job();
    long onHighJob = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED", LONG_AGO);
    long onLowJob = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED", LONG_AGO);
    CyclicBarrier start = new CyclicBarrier(2);
    AtomicInteger expired = new AtomicInteger();

    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> batch =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(() -> {
              expired.set(expireAllAtOnce(LocalDate.now()));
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
      "[APP-07] 지원 id와 공고 id가 엇갈린 지원이 청크 여러 개로 나뉜 배치의 응답 기한 취소와 그 작업자의 탈퇴(MemberAdminService.withdraw)를 동시에 실행해도 교착 없이 끝나고 모든 지원은 CANCELED(SYSTEM)이며 APPLICATION_EXPIRED는 배치가 취소한 지원 수만큼만 있다")
  void expireAndWithdrawDoNotDeadlock() throws Exception {
    int count = 51;
    long[] jobs = new long[count];
    for (int i = 0; i < count; i++) {
      jobs[i] = job();
    }
    long[] applications = new long[count];
    for (int i = 0; i < count; i++) {
      applications[i] =
          ApplicationFixture.insert(jdbc, jobs[count - 1 - i], worker, "APPLIED", LONG_AGO);
    }
    assertThat(applications[0]).isLessThan(applications[count - 1]);
    assertThat(jobs[0]).isLessThan(jobs[count - 1]);
    CyclicBarrier start = new CyclicBarrier(2);
    AtomicInteger expired = new AtomicInteger();

    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> batch =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(() -> {
              expired.set(expireInChunks(LocalDate.now()));
              return null;
            });
          });
      Future<String> withdraw =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(
                () -> memberAdminService.withdraw(worker, new ReasonRequest("탈퇴 사유입니다."), admin));
          });
      assertThat(batch.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo("OK");
      assertThat(withdraw.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo("OK");
    }

    DeadlockWatch.failIfAny();
    for (long id : applications) {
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
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(DISTINCT application_id) FROM notification"
                    + " WHERE type = 'APPLICATION_EXPIRED'",
                Integer.class))
        .isEqualTo(expired.get());
  }

  @RepeatedTest(10)
  @DisplayName(
      "[APP-07] 지원 id와 공고 id가 엇갈린 두 공고의 지원에 배치의 응답 기한 취소와 구인자·작업자 차단(ReportService.accept)을 동시에 실행해도 교착 없이 끝나고 두 지원은 CANCELED(SYSTEM)이며 APPLICATION_EXPIRED는 배치가 취소한 지원 수만큼만 있다")
  void expireAndBlockDoNotDeadlock() throws Exception {
    long lowJob = job();
    long highJob = job();
    long onHighJob = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED", LONG_AGO);
    long onLowJob = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED", LONG_AGO);
    long report = ReportFixture.insert(jdbc, poster, worker, LONG_AGO);
    CyclicBarrier start = new CyclicBarrier(2);
    AtomicInteger expired = new AtomicInteger();

    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> batch =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(() -> {
              expired.set(expireAllAtOnce(LocalDate.now()));
              return null;
            });
          });
      Future<String> block =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(() -> {
              reportService.accept(report, new ProcessRequest("신고 내용이 일치해 승인합니다."), admin);
              return null;
            });
          });
      assertThat(batch.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo("OK");
      assertThat(block.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo("OK");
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
      "[APP-07] 같은 APPLIED 지원에 배치의 취소와 구인자의 수락을 동시에 보내면 교착 없이 지원은 ACCEPTED 또는 CANCELED(SYSTEM) 하나이고 ACCEPTED이면 날짜의 accepted_count가 1 늘고 CANCELED이면 늘지 않으며 APPLICATION_EXPIRED는 취소된 경우에만 한 건이다")
  void expireAndAcceptEndInOneState() throws Exception {
    long job = job();
    long application = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", LONG_AGO);
    CyclicBarrier start = new CyclicBarrier(2);

    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> batch =
          executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(() -> expireAllAtOnce(LocalDate.now()));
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
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification"
                    + " WHERE type = 'APPLICATION_EXPIRED' AND application_id = ?",
                Integer.class,
                application))
        .isEqualTo("CANCELED".equals(status) ? 1 : 0);
  }

  private int expireAllAtOnce(LocalDate targetDate) {
    List<ExpirableApplication> targets = applicationService.findExpireTargets(targetDate);
    return new TransactionTemplate(transactionManager)
        .execute(status -> applicationService.expireUnanswered(targets))
        .size();
  }

  private int expireInChunks(LocalDate targetDate) {
    List<ExpirableApplication> targets = applicationService.findExpireTargets(targetDate);
    int expired = 0;
    for (int from = 0; from < targets.size(); from += CHUNK_SIZE) {
      List<ExpirableApplication> chunk =
          List.copyOf(targets.subList(from, Math.min(from + CHUNK_SIZE, targets.size())));
      expired +=
          new TransactionTemplate(transactionManager)
              .execute(status -> applicationService.expireUnanswered(chunk))
              .size();
    }
    return expired;
  }

  private long job() {
    return JobFixture.insert(
        jdbc, poster, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(FUTURE));
  }
}
