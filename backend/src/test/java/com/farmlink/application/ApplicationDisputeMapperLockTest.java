package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.DisputeStatus;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.LockProbe;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationDisputeMapperLockTest extends IntegrationTestBase {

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
    jdbc.update("DELETE FROM member WHERE email LIKE 'dml-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] findDisputeStatusForUpdate는 attendance_dispute 행을 FOR UPDATE로 잠가 다른 연결의 FOR SHARE를 막는다")
  void findDisputeStatusForUpdateLocksRowExclusively() {
    long posterId = MemberFixture.insert(jdbc, encoder, "dml-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "dml-worker@farm.com", "USER", "ACTIVE");
    LocalDate workDate = LocalDate.of(2031, 4, 1);
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, workDate);
    long id =
        jdbc.queryForObject(
            "SELECT id FROM attendance_dispute WHERE application_id = ?",
            Long.class,
            applicationId);

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          assertThat(mapper.findDisputeStatusForUpdate(id)).isEqualTo(DisputeStatus.RECEIVED);
          probe.assertExclusive("attendance_dispute", id);
        });
  }
}
