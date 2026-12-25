package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.LocalDateTime;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationStatusUpdateLockTest extends IntegrationTestBase {

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired ApplicationMapper mapper;
  @Autowired PlatformTransactionManager transactionManager;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'lock-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[MEM-05] 트랜잭션 안에서 job_application 행의 status를 바꾸는 UPDATE는 부모 job_post·member 행을 잠그지 않는다")
  void statusUpdateDoesNotLockParents() {
    long poster = MemberFixture.insert(jdbc, encoder, "lock-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "lock-worker@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");

    List<String> lockedTables =
        new TransactionTemplate(transactionManager)
            .execute(tx -> {
              mapper.cancel(
                  applicationId,
                  ApplicationStatus.APPLIED,
                  CanceledBy.SYSTEM,
                  LocalDateTime.of(2031, 3, 21, 9, 0),
                  null);
              List<String> tables = recordLockedTables();
              tx.setRollbackOnly();
              return tables;
            });

    assertThat(lockedTables).contains("job_application").doesNotContain("job_post", "member");
  }

  private static List<String> recordLockedTables() {
    DataSource root =
        new DriverManagerDataSource(IntegrationTestBase.jdbcUrl(), "root", dbPassword());
    return new JdbcTemplate(root)
        .queryForList(
            "SELECT DISTINCT OBJECT_NAME FROM performance_schema.data_locks"
                + " WHERE OBJECT_SCHEMA = 'farmlink' AND LOCK_TYPE = 'RECORD'",
            String.class);
  }
}
