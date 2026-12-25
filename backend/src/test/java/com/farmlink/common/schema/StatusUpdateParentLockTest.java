package com.farmlink.common.schema;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.settlement.mapper.SettlementMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import java.time.LocalDateTime;
import java.util.List;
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

class StatusUpdateParentLockTest extends IntegrationTestBase {

  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 2, 9, 0);

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired JobMapper jobMapper;
  @Autowired SettlementMapper settlementMapper;
  @Autowired PlatformTransactionManager transactionManager;

  private long posterId;
  private long workerId;

  @BeforeEach
  void setUp() {
    posterId = MemberFixture.insert(jdbc, encoder, "spl-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "spl-worker@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'spl-%@farm.com'");
  }

  @Test
  @DisplayName("[BAT-01] (E-14) job_post의 status를 바꾸는 UPDATE는 구인자 member 행을 잠그지 않는다")
  void jobPostStatusUpdateDoesNotLockPoster() {
    long jobId = JobFixture.insert(jdbc, posterId, "OPEN");

    assertThat(lockedTables(() -> jobMapper.closeLocked(List.of(jobId), NOW)))
        .contains("job_post")
        .doesNotContain("member");
    assertThat(lockedTables(() -> jobMapper.updateStatus(jobId, JobStatus.CLOSED, NOW)))
        .contains("job_post")
        .doesNotContain("member");
    assertThat(lockedTables(() -> jobMapper.cancelPost(jobId, "일정이 바뀌었습니다.", NOW)))
        .contains("job_post")
        .doesNotContain("member");
  }

  @Test
  @DisplayName("[PAY-01] settlement의 status를 바꾸는 UPDATE는 구인자와 작업자 member 행을 잠그지 않는다")
  void settlementStatusUpdateDoesNotLockMembers() {
    long jobId = JobFixture.insert(jdbc, posterId, "COMPLETED");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    long settlementId =
        SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 1, "UNPAID");

    assertThat(lockedTables(() -> settlementMapper.markPaid(settlementId, NOW)))
        .contains("settlement")
        .doesNotContain("member");
  }

  private List<String> lockedTables(Runnable update) {
    return new TransactionTemplate(transactionManager)
        .execute(tx -> {
          update.run();
          List<String> tables =
              new JdbcTemplate(
                      new DriverManagerDataSource(
                          IntegrationTestBase.jdbcUrl(), "root", IntegrationTestBase.dbPassword()))
                  .queryForList(
                      "SELECT DISTINCT OBJECT_NAME FROM performance_schema.data_locks"
                          + " WHERE OBJECT_SCHEMA = 'farmlink' AND LOCK_TYPE = 'RECORD'",
                      String.class);
          tx.setRollbackOnly();
          return tables;
        });
  }
}
