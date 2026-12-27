package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.member.domain.MemberGradeLock;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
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

class MemberLockMixedTest extends IntegrationTestBase {

  @Autowired MemberService memberService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PlatformTransactionManager transactionManager;

  private final LockProbe probe = new LockProbe();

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
          probe.assertExclusive("member", first);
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

          probe.assertShared("member", first);
        });
  }

  @Test
  @DisplayName(
      "[APP-05] lockMixedInRuns는 updateIds를 FOR UPDATE로, shareIds에만 있는 id를 FOR SHARE로 잠그고 id 오름차순으로 돌려준다")
  void lockMixedInRunsKeepsLockModes() {
    first = MemberFixture.insert(jdbc, passwordEncoder, "lock1@farm.com", "USER", "ACTIVE");
    second = MemberFixture.insert(jdbc, passwordEncoder, "lock2@farm.com", "USER", "ACTIVE");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<MemberLock> locks =
              memberService.lockMixedInRuns(List.of(second), List.of(second, first));

          assertThat(locks).extracting(MemberLock::id).containsExactly(first, second);
          probe.assertShared("member", first);
          probe.assertExclusive("member", second);
        });
  }

  @Test
  @DisplayName(
      "[JOB-01] 인자 하나짜리 lockForShare는 중복 id를 없애고 한 문장으로 FOR SHARE로 잠가 다른 FOR SHARE를 막지 않고 FOR UPDATE를 막는다")
  void lockForShareWithoutActiveIdLocksRowsShared() {
    first = MemberFixture.insert(jdbc, passwordEncoder, "lock1@farm.com", "ADMIN", "ACTIVE");
    second = MemberFixture.insert(jdbc, passwordEncoder, "lock2@farm.com", "USER", "ACTIVE");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          memberService.lockForShare(List.of(second, first, second));

          probe.assertShared("member", first);
          probe.assertShared("member", second);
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
          probe.assertShared("member", second);
        });
  }

  @Test
  @DisplayName("[GRD-02] lockForUpdate는 id 오름차순으로 모든 행을 FOR UPDATE로 잠그고 등급 정보를 함께 읽는다")
  void lockForUpdateLocksEveryRowAndReadsGrade() {
    first = MemberFixture.insert(jdbc, passwordEncoder, "lock1@farm.com", "USER", "ACTIVE");
    second = MemberFixture.insert(jdbc, passwordEncoder, "lock2@farm.com", "USER", "ACTIVE");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<MemberGradeLock> locks = memberService.lockForUpdate(List.of(second, first));

          assertThat(locks).extracting(MemberGradeLock::id).containsExactly(first, second);
          assertThat(locks).extracting(MemberGradeLock::gradeCode).doesNotContainNull();
          probe.assertExclusive("member", first);
          probe.assertExclusive("member", second);
        });
  }
}
