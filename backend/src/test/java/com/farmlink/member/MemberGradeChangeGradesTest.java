package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.LockProbe;
import com.farmlink.support.MemberFixture;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class MemberGradeChangeGradesTest extends IntegrationTestBase {

  @Autowired MemberService memberService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PlatformTransactionManager transactionManager;

  private final LockProbe probe = new LockProbe();

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member WHERE email LIKE 'mgc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[GRD-02] changeGrades는 ids의 행만 등급을 바꾸고 다른 회원의 등급은 그대로이며 ids를 FOR UPDATE로 잠그고 grade_locked_until은 건드리지 않는다")
  void changeGradesUpdatesOnlyGivenIdsAndLocksThem() {
    long first =
        MemberFixture.insert(jdbc, passwordEncoder, "mgc-first@farm.com", "USER", "ACTIVE");
    long second =
        MemberFixture.insert(jdbc, passwordEncoder, "mgc-second@farm.com", "USER", "ACTIVE");
    long other =
        MemberFixture.insert(jdbc, passwordEncoder, "mgc-other@farm.com", "USER", "ACTIVE");
    LocalDate firstLockedUntil = LocalDate.of(2031, 6, 1);
    LocalDate otherLockedUntil = LocalDate.of(2031, 5, 1);
    jdbc.update("UPDATE member SET grade_code = 'NORMAL' WHERE id = ?", other);
    jdbc.update("UPDATE member SET grade_locked_until = ? WHERE id = ?", firstLockedUntil, first);
    jdbc.update("UPDATE member SET grade_locked_until = ? WHERE id = ?", otherLockedUntil, other);

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          memberService.changeGrades(List.of(second, first), "GOOD");

          probe.assertExclusive("member", first);
          probe.assertExclusive("member", second);
          assertThat(grade(first)).isEqualTo("GOOD");
          assertThat(grade(second)).isEqualTo("GOOD");
          assertThat(grade(other)).isEqualTo("NORMAL");
          assertThat(lockedUntil(first)).isEqualTo(firstLockedUntil);
          assertThat(lockedUntil(other)).isEqualTo(otherLockedUntil);
        });

    assertThat(grade(first)).isEqualTo("GOOD");
    assertThat(grade(second)).isEqualTo("GOOD");
    assertThat(grade(other)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName("[GRD-02] changeGrades는 ids가 비어 있으면 예외 없이 끝나고 회원 등급이 그대로다")
  void changeGradesWithEmptyIdsDoesNothing() {
    long member =
        MemberFixture.insert(jdbc, passwordEncoder, "mgc-untouched@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET grade_code = 'NORMAL' WHERE id = ?", member);

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> memberService.changeGrades(List.of(), "GOOD"));

    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName("[GRD-02] changeGrades는 같은 회원 id가 겹쳐도 예외 없이 한 번만 잠그고 등급을 바꾼다")
  void changeGradesHandlesDuplicateIds() {
    long member =
        MemberFixture.insert(jdbc, passwordEncoder, "mgc-duplicate@farm.com", "USER", "ACTIVE");

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> memberService.changeGrades(List.of(member, member), "GOOD"));

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  private String grade(long id) {
    return jdbc.queryForObject("SELECT grade_code FROM member WHERE id = ?", String.class, id);
  }

  private LocalDate lockedUntil(long id) {
    Date value =
        jdbc.queryForObject("SELECT grade_locked_until FROM member WHERE id = ?", Date.class, id);
    return value == null ? null : value.toLocalDate();
  }
}
