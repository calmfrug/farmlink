package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.LockProbe;
import com.farmlink.support.MemberFixture;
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
}
