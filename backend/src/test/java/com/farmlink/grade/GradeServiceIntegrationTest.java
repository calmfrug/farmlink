package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.doReturn;

import com.farmlink.grade.dto.GradeChangeResult;
import com.farmlink.grade.service.GradeService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReviewFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class GradeServiceIntegrationTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDateTime IN_RANGE = LocalDateTime.of(2031, 3, 31, 10, 0);
  private static final LocalDateTime INITIAL_UPDATED_AT = LocalDateTime.of(2026, 12, 1, 9, 0);

  @Autowired JdbcTemplate jdbc;
  @Autowired GradeService gradeService;

  private long poster;
  private long job;
  private int deals;

  @BeforeEach
  void setUp() {
    doReturn(FIXED.instant()).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "gsi-poster@farm.com", "USER", "ACTIVE");
    job = JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, List.of(TARGET.minusDays(5)));
  }

  @Test
  @DisplayName(
      "[GRD-02] [GRD-08] 한 청크에 승급·강등·유지 회원이 섞이면 회원마다 등급·AUTO 이력 1행·알림 1행이 맞고 유지 회원은 셋 다 없으며 changed의 updated_at은 Clock 시각이다")
  void mixedChunkWritesGradesHistoriesAndNotificationsBatched() {
    long promoted = member("SPROUT", "gsi-promoted@farm.com");
    completed(promoted, 3);
    ratings(promoted, 3, 3, 3);
    long demoted = member("BEST", "gsi-demoted@farm.com");
    long kept = member("NORMAL", "gsi-kept@farm.com");
    completed(kept, 3);
    ratings(kept, 3, 3, 3);
    List<Long> ids = List.of(promoted, demoted, kept);

    List<GradeChangeResult> results =
        gradeService.recalculateAll(ids, TARGET, gradeService.findPoliciesHighestFirst());

    assertThat(results)
        .extracting(GradeChangeResult::memberId, GradeChangeResult::outcome)
        .containsExactly(
            tuple(promoted, GradeChangeResult.Outcome.CHANGED),
            tuple(demoted, GradeChangeResult.Outcome.CHANGED),
            tuple(kept, GradeChangeResult.Outcome.UNCHANGED));
    assertThat(grade(promoted)).isEqualTo("NORMAL");
    assertThat(grade(demoted)).isEqualTo("SPROUT");
    assertThat(grade(kept)).isEqualTo("NORMAL");
    assertThat(updatedAt(promoted)).isEqualTo(NOW);
    assertThat(updatedAt(demoted)).isEqualTo(NOW);
    assertThat(updatedAt(kept)).isEqualTo(INITIAL_UPDATED_AT);
    assertThat(history(promoted))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("before_grade", "SPROUT")
                .containsEntry("after_grade", "NORMAL")
                .containsEntry("change_type", "AUTO")
                .containsEntry("reason", null)
                .containsEntry("locked_until", null)
                .containsEntry("changed_by", null)
                .containsEntry("created_at", NOW));
    assertThat(history(demoted))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("before_grade", "BEST")
                .containsEntry("after_grade", "SPROUT")
                .containsEntry("change_type", "AUTO")
                .containsEntry("reason", null)
                .containsEntry("locked_until", null)
                .containsEntry("changed_by", null)
                .containsEntry("created_at", NOW));
    assertThat(history(kept)).isEmpty();
    assertThat(notifications(promoted))
        .singleElement()
        .satisfies(row -> {
          assertThat(row)
              .containsEntry("type", "GRADE_UP")
              .containsEntry("job_post_id", null)
              .containsEntry("application_id", null)
              .containsEntry("dedupe_key", null);
          assertThat((String) row.get("message")).contains("일반");
        });
    assertThat(notifications(demoted))
        .singleElement()
        .satisfies(row -> {
          assertThat(row)
              .containsEntry("type", "GRADE_DOWN")
              .containsEntry("job_post_id", null)
              .containsEntry("application_id", null)
              .containsEntry("dedupe_key", null);
          assertThat((String) row.get("message")).contains("새싹");
        });
    assertThat(notifications(kept)).isEmpty();
  }

  @Test
  @DisplayName("[GRD-02] 등급이 바뀐 회원의 만료된 grade_locked_until은 값이 그대로다")
  void expiredGradeLockedUntilIsKept() {
    long member = member("SPROUT", "gsi-expired@farm.com");
    LocalDate expired = TARGET.minusDays(1);
    jdbc.update("UPDATE member SET grade_locked_until = ? WHERE id = ?", expired, member);
    completed(member, 3);

    gradeService.recalculateAll(List.of(member), TARGET, gradeService.findPoliciesHighestFirst());

    assertThat(grade(member)).isEqualTo("NORMAL");
    assertThat(lockedUntil(member)).isEqualTo(expired);
    assertThat(history(member)).hasSize(1);
    assertThat(notifications(member)).hasSize(1);
  }

  private long member(String gradeCode, String email) {
    long id = MemberFixture.insert(jdbc, passwordEncoder, email, "USER", "ACTIVE");
    jdbc.update(
        "UPDATE member SET grade_code = ?, updated_at = ? WHERE id = ?",
        gradeCode,
        INITIAL_UPDATED_AT,
        id);
    return id;
  }

  private void completed(long member, int count) {
    for (int i = 0; i < count; i++) {
      long counterpart =
          MemberFixture.insertCounterpart(jdbc, "gsi-deal" + (++deals) + "@farm.com");
      long dealJob =
          JobFixture.insert(jdbc, counterpart, "CLOSED", CREATED_AT, List.of(TARGET.minusDays(5)));
      ApplicationFixture.insertFinished(jdbc, dealJob, member, "COMPLETED", IN_RANGE);
    }
  }

  private void ratings(long member, int... ratings) {
    for (int rating : ratings) {
      long application = ApplicationFixture.insert(jdbc, job, poster, "REJECTED");
      ReviewFixture.insert(jdbc, application, poster, member, rating, IN_RANGE);
    }
  }

  private String grade(long member) {
    return jdbc.queryForObject("SELECT grade_code FROM member WHERE id = ?", String.class, member);
  }

  private LocalDateTime updatedAt(long member) {
    return jdbc.queryForObject(
        "SELECT updated_at FROM member WHERE id = ?", LocalDateTime.class, member);
  }

  private LocalDate lockedUntil(long member) {
    Date value =
        jdbc.queryForObject(
            "SELECT grade_locked_until FROM member WHERE id = ?", Date.class, member);
    return value == null ? null : value.toLocalDate();
  }

  private List<Map<String, Object>> history(long member) {
    return jdbc.queryForList(
        "SELECT before_grade, after_grade, change_type, reason, locked_until, changed_by,"
            + " created_at FROM grade_history WHERE member_id = ? ORDER BY id",
        member);
  }

  private List<Map<String, Object>> notifications(long member) {
    return jdbc.queryForList(
        "SELECT type, message, job_post_id, application_id, dedupe_key FROM notification"
            + " WHERE member_id = ? ORDER BY id",
        member);
  }
}
