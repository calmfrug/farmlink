package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.seeker.domain.JobOffer;
import com.farmlink.seeker.mapper.JobOfferMapper;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.LockProbe;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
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

class JobOfferMapperLockTest extends IntegrationTestBase {

  @Autowired JobOfferMapper mapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private final LockProbe probe = new LockProbe();
  private long posterId;
  private long jobId;
  private long postId;
  private long offerId;
  private long workerId;

  @BeforeEach
  void insertOffer() {
    posterId = MemberFixture.insert(jdbc, encoder, "jol-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "jol-worker@farm.com", "USER", "ACTIVE");
    jobId = JobFixture.insert(jdbc, posterId, "OPEN");
    postId =
        SeekerPostFixture.insert(
            jdbc,
            workerId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 3, 12)));
    offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_offer");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'jol-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] findByIdsForUpdate는 역순으로 받은 id 목록의 job_offer 행을 id 오름차순으로 읽으며 모두 FOR UPDATE로 잠근다")
  void findByIdsForUpdateLocksRowsExclusively() {
    long secondJob = JobFixture.insert(jdbc, posterId, "OPEN");
    long secondOffer =
        JobOfferFixture.insert(jdbc, secondJob, postId, posterId, workerId, "OFFERED");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<JobOffer> offers = mapper.findByIdsForUpdate(List.of(secondOffer, offerId));

          assertThat(offers).extracting(JobOffer::getId).containsExactly(offerId, secondOffer);
          probe.assertExclusive("job_offer", offerId);
          probe.assertExclusive("job_offer", secondOffer);
        });
  }

  @Test
  @DisplayName("[SEK-03] findByIdForUpdate는 job_offer 행을 FOR UPDATE로 잠가 다른 연결의 FOR SHARE를 막는다")
  void findByIdForUpdateLocksRowExclusively() {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          JobOffer offer = mapper.findByIdForUpdate(offerId);

          assertThat(offer.getWorkerId()).isEqualTo(workerId);
          probe.assertExclusive("job_offer", offerId);
        });
  }
}
