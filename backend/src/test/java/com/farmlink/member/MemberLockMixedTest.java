package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class MemberLockMixedTest extends IntegrationTestBase {

  @Autowired MemberService memberService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PlatformTransactionManager transactionManager;

  private final JdbcTemplate other =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), dbUsername(), dbPassword()));

  private long first;
  private long second;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member WHERE email IN ('lock1@farm.com', 'lock2@farm.com')");
  }

  @Test
  @DisplayName("[MEM-06] lockMixed는 두 목록에 모두 있는 id를 FOR UPDATE로 한 번만 잠그고 결과에 한 번만 담는다")
  void sameIdInBothListsIsLockedOnceForUpdate() {
    first = MemberFixture.insert(jdbc, passwordEncoder, "lock1@farm.com", "ADMIN", "ACTIVE");
    second = MemberFixture.insert(jdbc, passwordEncoder, "lock2@farm.com", "USER", "ACTIVE");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<MemberLock> locks = memberService.lockMixed(List.of(first, second), List.of(first));

          assertThat(locks).extracting(MemberLock::id).containsExactly(first, second);
          assertThatThrownBy(() ->
                  other.queryForObject(
                      "SELECT id FROM member WHERE id = ? FOR SHARE NOWAIT", Long.class, first))
              .isInstanceOf(DataAccessException.class);
        });
  }

  @Test
  @DisplayName("[MEM-06] lockMixed는 shareIds에만 있는 id를 FOR SHARE로 잠가 다른 FOR SHARE를 막지 않는다")
  void shareOnlyIdAllowsOtherShare() {
    first = MemberFixture.insert(jdbc, passwordEncoder, "lock1@farm.com", "ADMIN", "ACTIVE");
    second = MemberFixture.insert(jdbc, passwordEncoder, "lock2@farm.com", "USER", "ACTIVE");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          memberService.lockMixed(List.of(second), List.of(first));

          assertThat(
                  other.queryForObject(
                      "SELECT id FROM member WHERE id = ? FOR SHARE NOWAIT", Long.class, first))
              .isEqualTo(first);
          assertThatThrownBy(() ->
                  other.queryForObject(
                      "SELECT id FROM member WHERE id = ? FOR UPDATE NOWAIT", Long.class, first))
              .isInstanceOf(DataAccessException.class);
        });
  }

  @Test
  @DisplayName("[JOB-01] lockForShare는 id 오름차순으로 FOR SHARE로 잠가 다른 FOR SHARE를 막지 않고 FOR UPDATE를 막는다")
  void lockForShareLocksInAscendingOrder() {
    first = MemberFixture.insert(jdbc, passwordEncoder, "lock1@farm.com", "ADMIN", "ACTIVE");
    second = MemberFixture.insert(jdbc, passwordEncoder, "lock2@farm.com", "USER", "ACTIVE");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<MemberLock> locks = memberService.lockForShare(List.of(second, first), second);

          assertThat(locks).extracting(MemberLock::id).containsExactly(first, second);
          assertThat(
                  other.queryForObject(
                      "SELECT id FROM member WHERE id = ? FOR SHARE NOWAIT", Long.class, second))
              .isEqualTo(second);
          assertThatThrownBy(() ->
                  other.queryForObject(
                      "SELECT id FROM member WHERE id = ? FOR UPDATE NOWAIT", Long.class, second))
              .isInstanceOf(DataAccessException.class);
        });
  }
}
