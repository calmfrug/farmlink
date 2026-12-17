package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.LockProbe;
import com.farmlink.support.MemberFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class PurgeJobLockTest extends IntegrationTestBase {

  private static final LocalDate TARGET_DATE = LocalDate.of(2027, 2, 1);

  @Autowired JobService jobService;
  @Autowired MemberService memberService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private final LockProbe probe = new LockProbe();
  private long memberId;
  private List<Long> jobIds = List.of();

  @BeforeEach
  void setUp() {
    memberId = MemberFixture.insert(jdbc, encoder, "purge-lock@farm.com", "USER", "WITHDRAWN");
    jdbc.update(
        "UPDATE member SET withdrawn_at = ? WHERE id = ?",
        LocalDateTime.of(2027, 1, 2, 10, 0),
        memberId);
  }

  @AfterEach
  void cleanUp() {
    for (Long jobId : jobIds) {
      jdbc.update("DELETE FROM job_post_date WHERE job_post_id = ?", jobId);
      jdbc.update("DELETE FROM job_post WHERE id = ?", jobId);
    }
    jdbc.update("DELETE FROM member WHERE id = ?", memberId);
  }

  @Test
  @DisplayName("[PRV-04] lockPostsOfPoster는 그 구인자의 공고를 id 오름차순으로 FOR UPDATE로 잠근다")
  void lockPostsOfPosterLocksEachPostForUpdate() {
    long first = JobFixture.insert(jdbc, memberId, "COMPLETED");
    long second = JobFixture.insert(jdbc, memberId, "CANCELED");
    jobIds = List.of(first, second);

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<Long> locked = jobService.lockPostsOfPoster(memberId);

          assertThat(locked).containsExactly(first, second);
          probe.assertExclusive("job_post", first);
          probe.assertExclusive("job_post", second);
        });
  }

  @Test
  @DisplayName("[PRV-04] lockForPurge는 대상 회원 행을 FOR UPDATE로 잠근다")
  void lockForPurgeLocksMemberForUpdate() {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          assertThat(memberService.lockForPurge(memberId, TARGET_DATE)).isTrue();
          probe.assertExclusive("member", memberId);
        });
  }
}
