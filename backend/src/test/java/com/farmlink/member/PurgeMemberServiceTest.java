package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PurgeMemberServiceTest extends IntegrationTestBase {

  private static final LocalDate TARGET_DATE = LocalDate.of(2027, 2, 1);

  @Autowired MemberService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName(
      "[PRV-04] findPurgeTargets는 targetDate가 탈퇴일+30일인 회원만 돌려주고 29일째·파기 완료·ACTIVE·SUSPENDED는 제외한다")
  void findsOnlyMaturingWithdrawnMember() {
    long target =
        member(
            "purge-exact@farm.com",
            "WITHDRAWN",
            LocalDateTime.of(2027, 1, 2, 23, 59, 59),
            null,
            "46");
    long notYet =
        member("purge-29@farm.com", "WITHDRAWN", LocalDateTime.of(2027, 1, 3, 0, 0, 0), null, "46");
    long alreadyPurged =
        member(
            "purge-done@farm.com",
            "WITHDRAWN",
            LocalDateTime.of(2026, 12, 1, 9, 0),
            LocalDateTime.of(2027, 1, 15, 12, 0),
            "46");
    long active =
        member("purge-active@farm.com", "ACTIVE", LocalDateTime.of(2026, 12, 1, 9, 0), null, "46");
    long suspended =
        member(
            "purge-suspended@farm.com",
            "SUSPENDED",
            LocalDateTime.of(2026, 12, 1, 9, 0),
            null,
            "46");

    List<Long> targets = service.findPurgeTargets(TARGET_DATE);

    assertThat(targets).containsExactly(target);
  }

  @Test
  @DisplayName("[PRV-04] findPurgeTargets는 여러 대상을 id 오름차순으로 돌려준다")
  void findsTargetsInIdOrder() {
    long first =
        member(
            "purge-order1@farm.com",
            "WITHDRAWN",
            LocalDateTime.of(2026, 12, 20, 10, 0),
            null,
            "46");
    member("purge-order-skip@farm.com", "ACTIVE", LocalDateTime.of(2026, 12, 1, 9, 0), null, "46");
    long second =
        member(
            "purge-order2@farm.com", "WITHDRAWN", LocalDateTime.of(2027, 1, 2, 0, 0), null, "46");

    List<Long> targets = service.findPurgeTargets(TARGET_DATE);

    assertThat(targets).containsExactly(first, second);
  }

  @Test
  @DisplayName("[PRV-04] lockForPurge는 ACTIVE·29일째·이미 purged_at이 있는 회원이면 false다")
  void lockForPurgeReturnsFalseForNonTargets() {
    long active =
        member(
            "purge-lock-active@farm.com",
            "ACTIVE",
            LocalDateTime.of(2026, 12, 1, 9, 0),
            null,
            "46");
    long notYet =
        member(
            "purge-lock-29@farm.com",
            "WITHDRAWN",
            LocalDateTime.of(2027, 1, 3, 0, 0, 0),
            null,
            "46");
    long alreadyPurged =
        member(
            "purge-lock-done@farm.com",
            "WITHDRAWN",
            LocalDateTime.of(2026, 12, 1, 9, 0),
            LocalDateTime.of(2027, 1, 15, 12, 0),
            "46");

    assertThat(service.lockForPurge(active, TARGET_DATE)).isFalse();
    assertThat(service.lockForPurge(notYet, TARGET_DATE)).isFalse();
    assertThat(service.lockForPurge(alreadyPurged, TARGET_DATE)).isFalse();
  }

  @Test
  @DisplayName(
      "[PRV-04] lockForPurge는 대상이면 true이고 markPurged는 region_code를 NULL로, purged_at과 updated_at을 처리 시각으로 채운다")
  void marksTargetPurged() {
    long id =
        member("purge-mark@farm.com", "WITHDRAWN", LocalDateTime.of(2027, 1, 2, 10, 0), null, "46");
    String passwordBefore =
        jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, id);

    assertThat(service.lockForPurge(id, TARGET_DATE)).isTrue();
    service.markPurged(id);

    assertThat(jdbc.queryForObject("SELECT region_code FROM member WHERE id = ?", String.class, id))
        .isNull();
    LocalDateTime purgedAt =
        jdbc.queryForObject("SELECT purged_at FROM member WHERE id = ?", LocalDateTime.class, id);
    LocalDateTime updatedAt =
        jdbc.queryForObject("SELECT updated_at FROM member WHERE id = ?", LocalDateTime.class, id);
    assertThat(purgedAt).isNotNull();
    assertThat(updatedAt).isEqualTo(purgedAt);
    assertThat(jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, id))
        .isEqualTo(passwordBefore);
  }

  private long member(
      String email,
      String status,
      LocalDateTime withdrawnAt,
      LocalDateTime purgedAt,
      String regionCode) {
    long id = MemberFixture.insert(jdbc, encoder, email, "USER", status);
    jdbc.update(
        "UPDATE member SET withdrawn_at = ?, purged_at = ?, region_code = ? WHERE id = ?",
        withdrawnAt,
        purgedAt,
        regionCode,
        id);
    return id;
  }
}
