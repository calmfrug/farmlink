package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.job.domain.JobPost;
import com.farmlink.job.mapper.JobMapper;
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

class JobMapperLockTest extends IntegrationTestBase {

  @Autowired JobMapper mapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private final LockProbe probe = new LockProbe();

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'jml-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-07] findPostsForUpdate는 역순으로 받은 id 목록의 job_post 행을 id 오름차순으로 읽으며 모두 FOR UPDATE로 잠근다")
  void findPostsForUpdateLocksRowsExclusively() {
    long posterId = MemberFixture.insert(jdbc, encoder, "jml-poster@farm.com", "USER", "ACTIVE");
    long first = JobFixture.insert(jdbc, posterId, "OPEN");
    long second = JobFixture.insert(jdbc, posterId, "OPEN");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<JobPost> posts = mapper.findPostsForUpdate(List.of(second, first));

          assertThat(posts).extracting(JobPost::getId).containsExactly(first, second);
          probe.assertExclusive("job_post", first);
          probe.assertExclusive("job_post", second);
        });
  }
}
