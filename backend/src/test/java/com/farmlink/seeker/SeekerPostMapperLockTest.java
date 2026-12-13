package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.seeker.domain.SeekerPost;
import com.farmlink.seeker.mapper.SeekerPostMapper;
import com.farmlink.support.IntegrationTestBase;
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

class SeekerPostMapperLockTest extends IntegrationTestBase {

  @Autowired SeekerPostMapper mapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private final LockProbe probe = new LockProbe();
  private long memberId;
  private long postId;

  @BeforeEach
  void insertPost() {
    memberId = MemberFixture.insert(jdbc, encoder, "spl-seeker@farm.com", "USER", "ACTIVE");
    postId =
        SeekerPostFixture.insert(
            jdbc,
            memberId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 3, 12)));
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'spl-%@farm.com'");
  }

  @Test
  @DisplayName("[SEK-01] findByIdForUpdate는 seeker_post 행을 FOR UPDATE로 잠가 다른 연결의 FOR SHARE를 막는다")
  void findByIdForUpdateLocksRowExclusively() {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          SeekerPost post = mapper.findByIdForUpdate(postId);

          assertThat(post.getMemberId()).isEqualTo(memberId);
          probe.assertExclusive("seeker_post", postId);
        });
  }

  @Test
  @DisplayName("[SEK-03] findByIdForShare는 seeker_post 행을 FOR SHARE로 잠가 다른 연결의 FOR UPDATE를 막는다")
  void findByIdForShareLocksRowShared() {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          SeekerPost post = mapper.findByIdForShare(postId);

          assertThat(post.getMemberId()).isEqualTo(memberId);
          probe.assertShared("seeker_post", postId);
        });
  }

  @Test
  @DisplayName(
      "[SEK-01] findOpenByMemberForUpdate는 그 회원의 OPEN 구직 글을 FOR UPDATE로 잠가 다른 연결의 FOR SHARE를 막는다")
  void findOpenByMemberForUpdateLocksRowExclusively() {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          SeekerPost post = mapper.findOpenByMemberForUpdate(memberId);

          assertThat(post.getId()).isEqualTo(postId);
          probe.assertExclusive("seeker_post", postId);
        });
  }
}
