package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.dto.GradeChangeResult;
import com.farmlink.grade.service.GradeService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class GradeRecalculateConcurrencyTest extends IntegrationTestBase {

  private static final int REPEAT = 20;
  private static final String REASON = "우수 활동 회원으로 지정합니다.";

  @Autowired GradeService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired Clock clock;

  private long userId;
  private long adminId;

  @BeforeEach
  void setUp() {
    userId = MemberFixture.insert(jdbc, encoder, "grc-user@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "grc-admin@farm.com", "ADMIN", "ACTIVE");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM grade_history WHERE member_id = ?", userId);
    jdbc.update("DELETE FROM member_history WHERE member_id = ?", userId);
    jdbc.update("DELETE FROM member WHERE email LIKE 'grc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[GRD-03] 관리자 등급 지정(내일 만료)이 먼저면 recalculate는 건너뛰고 등급은 지정 값이며, recalculate가 먼저면 등급이 바뀐 뒤 지정이 덮어써 최종 grade_code는 지정 값이다")
  void assignAndRecalculateInEachOrder() {
    reset();
    service.assign(userId, new GradeAssignRequest("GOOD", REASON, tomorrow()), adminId);
    GradeChangeResult afterAssign = recalculate(targetDate());

    assertThat(afterAssign.outcome()).isEqualTo(GradeChangeResult.Outcome.SKIPPED);
    assertThat(gradeCode()).isEqualTo("GOOD");
    assertFinalState(afterAssign);

    reset();
    GradeChangeResult beforeAssign = recalculate(targetDate());
    service.assign(userId, new GradeAssignRequest("GOOD", REASON, tomorrow()), adminId);

    assertThat(beforeAssign.outcome()).isEqualTo(GradeChangeResult.Outcome.CHANGED);
    assertThat(gradeCode()).isEqualTo("GOOD");
    assertFinalState(beforeAssign);
  }

  @Test
  @DisplayName(
      "[GRD-03] 같은 회원에 관리자 등급 지정(내일 만료)과 recalculate를 동시에 20회 실행하면 어느 쪽이 먼저 잠그든 최종 grade_code는 지정 값이고 이력은 그 순서와 맞는다")
  void assignAndRecalculateTogether() throws Exception {
    for (int i = 0; i < REPEAT; i++) {
      reset();

      GradeChangeResult result = runTogether();

      assertThat(gradeCode()).as("반복 %d", i).isEqualTo("GOOD");
      assertFinalState(result);
    }
  }

  private void assertFinalState(GradeChangeResult recalculated) {
    assertThat(
            jdbc.queryForObject(
                    "SELECT grade_locked_until FROM member WHERE id = ?", Date.class, userId)
                .toLocalDate())
        .isEqualTo(tomorrow());
    List<Map<String, Object>> history =
        jdbc.queryForList(
            "SELECT before_grade, after_grade, change_type FROM grade_history"
                + " WHERE member_id = ? ORDER BY id",
            userId);
    if (recalculated.outcome() == GradeChangeResult.Outcome.SKIPPED) {
      assertThat(history)
          .singleElement()
          .satisfies(row ->
              assertThat(row)
                  .containsEntry("change_type", "MANUAL")
                  .containsEntry("before_grade", "BEST")
                  .containsEntry("after_grade", "GOOD"));
      return;
    }
    assertThat(recalculated.outcome()).isEqualTo(GradeChangeResult.Outcome.CHANGED);
    assertThat(history).hasSize(2);
    assertThat(history.get(0))
        .containsEntry("change_type", "AUTO")
        .containsEntry("before_grade", "BEST")
        .containsEntry("after_grade", "SPROUT");
    assertThat(history.get(1))
        .containsEntry("change_type", "MANUAL")
        .containsEntry("before_grade", "SPROUT")
        .containsEntry("after_grade", "GOOD");
  }

  private void reset() {
    jdbc.update(
        "UPDATE member SET grade_code = 'BEST', grade_locked_until = NULL WHERE id = ?", userId);
    jdbc.update("DELETE FROM grade_history WHERE member_id = ?", userId);
    jdbc.update("DELETE FROM member_history WHERE member_id = ?", userId);
  }

  private String gradeCode() {
    return jdbc.queryForObject("SELECT grade_code FROM member WHERE id = ?", String.class, userId);
  }

  private LocalDate tomorrow() {
    return LocalDate.now(clock).plusDays(1);
  }

  private LocalDate targetDate() {
    return LocalDate.now(clock).minusDays(1);
  }

  private GradeChangeResult runTogether() throws Exception {
    LocalDate lockedUntil = tomorrow();
    LocalDate targetDate = targetDate();
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<?> assign =
          executor.submit(() -> {
            start.await();
            return service.assign(
                userId, new GradeAssignRequest("GOOD", REASON, lockedUntil), adminId);
          });
      Future<GradeChangeResult> recalculate =
          executor.submit(() -> {
            start.await();
            return recalculate(targetDate);
          });
      start.countDown();
      assign.get();
      return recalculate.get();
    }
  }

  private GradeChangeResult recalculate(LocalDate targetDate) {
    return service
        .recalculateAll(List.of(userId), targetDate, service.findPoliciesHighestFirst())
        .getFirst();
  }
}
