package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.PendingSchedule;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.LockProbe;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationMapperLockTest extends IntegrationTestBase {

  @Autowired ApplicationMapper mapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private final LockProbe probe = new LockProbe();

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'aml-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-07] findByIdsForUpdate는 역순으로 받은 id 목록의 job_application 행을 id 오름차순으로 읽으며 모두 FOR UPDATE로 잠근다")
  void findByIdsForUpdateLocksRowsExclusively() {
    long posterId = MemberFixture.insert(jdbc, encoder, "aml-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "aml-worker@farm.com", "USER", "ACTIVE");
    long firstJob = JobFixture.insert(jdbc, posterId, "OPEN");
    long secondJob = JobFixture.insert(jdbc, posterId, "OPEN");
    long first = ApplicationFixture.insert(jdbc, firstJob, workerId, "APPLIED");
    long second = ApplicationFixture.insert(jdbc, secondJob, workerId, "APPLIED");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<JobApplication> applications = mapper.findByIdsForUpdate(List.of(second, first));

          assertThat(applications).extracting(JobApplication::getId).containsExactly(first, second);
          probe.assertExclusive("job_application", first);
          probe.assertExclusive("job_application", second);
        });
  }

  @Test
  @DisplayName(
      "[APP-07] findAvailableByIdsForUpdate는 다른 트랜잭션이 잠근 지원을 기다리지 않고 빼며 잠기지 않은 지원만 id 오름차순으로 읽으며 FOR UPDATE로 잠근다")
  void findAvailableByIdsForUpdateSkipsLockedRow() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "aml-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "aml-worker@farm.com", "USER", "ACTIVE");
    long first = apply(posterId, workerId);
    long held = apply(posterId, workerId);
    long last = apply(posterId, workerId);

    try (Connection holder = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword())) {
      holder.setAutoCommit(false);
      try (PreparedStatement statement =
          holder.prepareStatement("SELECT id FROM job_application WHERE id = ? FOR UPDATE")) {
        statement.setLong(1, held);
        statement.executeQuery();

        new TransactionTemplate(transactionManager)
            .executeWithoutResult(tx -> {
              List<JobApplication> applications =
                  mapper.findAvailableByIdsForUpdate(List.of(last, held, first));

              assertThat(applications)
                  .extracting(JobApplication::getId)
                  .containsExactly(first, last);
              probe.assertExclusive("job_application", first);
              probe.assertExclusive("job_application", last);
            });
      } finally {
        holder.rollback();
      }
    }
  }

  private long apply(long posterId, long workerId) {
    return ApplicationFixture.insert(
        jdbc, JobFixture.insert(jdbc, posterId, "OPEN"), workerId, "APPLIED");
  }

  @Test
  @DisplayName(
      "[BAT-01] lockPendingSchedulesForUpdate는 역순 id 목록에서 PENDING 근무만 id 오름차순으로 읽으며 모두 FOR UPDATE로 잠근다")
  void lockPendingSchedulesForUpdateLocksPendingRowsExclusively() {
    long posterId = MemberFixture.insert(jdbc, encoder, "aml-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "aml-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "CLOSED",
            java.time.LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(
                LocalDate.of(2031, 3, 30), LocalDate.of(2031, 3, 31), LocalDate.of(2031, 4, 1)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, LocalDate.of(2031, 3, 30));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, LocalDate.of(2031, 3, 31));
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, LocalDate.of(2031, 4, 1), "POSTER");
    long first = WorkScheduleFixture.idOf(jdbc, applicationId, LocalDate.of(2031, 3, 30));
    long second = WorkScheduleFixture.idOf(jdbc, applicationId, LocalDate.of(2031, 3, 31));
    long attended = WorkScheduleFixture.idOf(jdbc, applicationId, LocalDate.of(2031, 4, 1));

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<Long> ids = mapper.lockPendingSchedulesForUpdate(List.of(second, attended, first));

          assertThat(ids).containsExactly(first, second);
          probe.assertExclusive("work_schedule", first);
          probe.assertExclusive("work_schedule", second);
        });
  }

  @Test
  @DisplayName(
      "[JOB-05] findPendingSchedulesForUpdate는 역순 id 목록에서 PENDING 근무만 id 오름차순으로 읽으며 모두 FOR UPDATE로 잠근다")
  void findPendingSchedulesForUpdateLocksPendingRowsExclusively() {
    long posterId = MemberFixture.insert(jdbc, encoder, "aml-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "aml-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "CLOSED",
            java.time.LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(
                LocalDate.of(2031, 3, 30), LocalDate.of(2031, 3, 31), LocalDate.of(2031, 4, 1)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, LocalDate.of(2031, 3, 30));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, LocalDate.of(2031, 3, 31));
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, LocalDate.of(2031, 4, 1), "POSTER");
    long first = WorkScheduleFixture.idOf(jdbc, applicationId, LocalDate.of(2031, 3, 30));
    long second = WorkScheduleFixture.idOf(jdbc, applicationId, LocalDate.of(2031, 3, 31));
    long attended = WorkScheduleFixture.idOf(jdbc, applicationId, LocalDate.of(2031, 4, 1));

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<PendingSchedule> schedules =
              mapper.findPendingSchedulesForUpdate(List.of(second, attended, first));

          assertThat(schedules).extracting(PendingSchedule::id).containsExactly(first, second);
          probe.assertExclusive("work_schedule", first);
          probe.assertExclusive("work_schedule", second);
        });
  }
}
