package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationExpireLockTest extends IntegrationTestBase {

  private static final LocalDateTime LONG_AGO = LocalDateTime.of(2020, 1, 1, 9, 0);
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 25);
  private static final LocalDate FUTURE = LocalDate.of(2031, 6, 1);

  @Autowired ApplicationService applicationService;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long poster;
  private long worker;

  @BeforeEach
  void setUp() {
    poster = MemberFixture.insert(jdbc, encoder, "ael-poster@farm.com", "USER", "ACTIVE");
    worker = MemberFixture.insert(jdbc, encoder, "ael-worker@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'ael-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-07] 잠긴 공고가 있어도 expireUnanswered는 기다리지 않고 무관한 공고의 지원만 취소하며 잠긴 공고의 지원은 APPLIED로 남는다")
  void expireUnansweredSkipsLockedJobWithoutWaiting() throws Exception {
    long lowJob = job();
    long highJob = job();
    long lowApplication = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED", LONG_AGO);
    long highApplication = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED", LONG_AGO);
    Connection holder = openLockHolder();
    try {
      lockJob(holder, highJob);

      List<Long> expired = expireAll();

      assertThat(expired).containsExactly(lowApplication);
      assertThat(application(lowApplication))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
      assertThat(application(highApplication)).containsEntry("status", "APPLIED");
      assertThat(notificationCount(lowApplication)).isEqualTo(1);
      assertThat(notificationCount(highApplication)).isZero();
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName("[APP-07] 묶음의 공고가 모두 잠겨 있으면 expireUnanswered는 빈 목록으로 끝나고 지원 상태와 알림이 바뀌지 않는다")
  void expireUnansweredReturnsEmptyWhenAllJobsLocked() throws Exception {
    long lowJob = job();
    long highJob = job();
    long lowApplication = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED", LONG_AGO);
    long highApplication = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED", LONG_AGO);
    Connection holder = openLockHolder();
    try {
      lockJob(holder, lowJob);
      lockJob(holder, highJob);

      List<Long> expired = expireAll();

      assertThat(expired).isEmpty();
      assertThat(application(lowApplication)).containsEntry("status", "APPLIED");
      assertThat(application(highApplication)).containsEntry("status", "APPLIED");
      assertThat(notificationCount(lowApplication)).isZero();
      assertThat(notificationCount(highApplication)).isZero();
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName("[APP-07] expireUnansweredOfJob은 공고 잠금이 풀리기를 기다렸다가 그 공고의 지원을 취소하고 알림을 만든다")
  void expireUnansweredOfJobWaitsForJobLock() throws Exception {
    long job = job();
    long application = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", LONG_AGO);
    List<ExpirableApplication> targets = applicationService.findExpireTargets(TARGET);
    JdbcTemplate root =
        new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "root", dbPassword()));
    ExecutorService executor = Executors.newSingleThreadExecutor();
    Connection holder = openLockHolder();
    try {
      lockJob(holder, job);
      Future<List<Long>> expired =
          executor.submit(() -> applicationService.expireUnansweredOfJob(job, targets));
      await()
          .atMost(Duration.ofSeconds(2))
          .pollInterval(Duration.ofMillis(20))
          .until(() ->
              root.queryForObject(
                      "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class)
                  == 1);
      assertThat(expired.isDone()).isFalse();
      holder.rollback();

      assertThat(expired.get(5, TimeUnit.SECONDS)).containsExactly(application);
      assertThat(application(application))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
      assertThat(notificationCount(application)).isEqualTo(1);
    } finally {
      rollbackAndClose(holder);
      executor.shutdownNow();
    }
  }

  private List<Long> expireAll() {
    List<ExpirableApplication> targets = applicationService.findExpireTargets(TARGET);
    return new TransactionTemplate(transactionManager)
        .execute(status -> applicationService.expireUnanswered(targets));
  }

  private long job() {
    return JobFixture.insert(
        jdbc, poster, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(FUTURE));
  }

  private Map<String, Object> application(long id) {
    return jdbc.queryForMap("SELECT status, canceled_by FROM job_application WHERE id = ?", id);
  }

  private int notificationCount(long applicationId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE type = 'APPLICATION_EXPIRED'"
            + " AND application_id = ?",
        Integer.class,
        applicationId);
  }

  private Connection openLockHolder() throws SQLException {
    Connection connection = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword());
    connection.setAutoCommit(false);
    return connection;
  }

  private void lockJob(Connection connection, long jobId) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT id FROM job_post WHERE id = ? FOR UPDATE")) {
      statement.setLong(1, jobId);
      try (ResultSet result = statement.executeQuery()) {
        assertThat(result.next()).isTrue();
      }
    }
  }

  private void rollbackAndClose(Connection connection) {
    try {
      connection.rollback();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    } finally {
      try {
        connection.close();
      } catch (SQLException e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
