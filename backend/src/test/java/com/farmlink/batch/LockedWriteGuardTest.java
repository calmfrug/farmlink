package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.common.sql.LockedRows;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.seeker.mapper.JobOfferMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.WorkScheduleFixture;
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
class LockedWriteGuardTest extends IntegrationTestBase {

  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);

  @Autowired JobMapper jobMapper;
  @Autowired ApplicationMapper applicationMapper;
  @Autowired JobOfferMapper jobOfferMapper;
  @Autowired MemberMapper memberMapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName("[BAT-01] cancelLocked는 APPLIED가 아닌 행을 바꾸지 않아 바뀐 행 수가 부족하고 requireAll이 예외를 던진다")
  void cancelLockedChecksStatusAndCount() {
    long poster = member("lwg-cancel-poster@farm.com");
    long worker1 = member("lwg-cancel-w1@farm.com");
    long worker2 = member("lwg-cancel-w2@farm.com");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    long applied = ApplicationFixture.insert(jdbc, job, worker1, "APPLIED");
    long accepted = ApplicationFixture.insert(jdbc, job, worker2, "ACCEPTED");
    List<Long> ids = List.of(applied, accepted);

    assertThatThrownBy(() ->
            LockedRows.requireAll(
                ids, applicationMapper.cancelLocked(ids, CanceledBy.POSTER, NOW, "사유")))
        .isInstanceOf(IllegalStateException.class);

    assertThat(status("job_application", applied)).isEqualTo("CANCELED");
    assertThat(status("job_application", accepted)).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName("[BAT-01] finishLocked는 ACCEPTED가 아닌 행을 바꾸지 않아 바뀐 행 수가 부족하고 requireAll이 예외를 던진다")
  void finishLockedChecksStatusAndCount() {
    long poster = member("lwg-finish-poster@farm.com");
    long worker1 = member("lwg-finish-w1@farm.com");
    long worker2 = member("lwg-finish-w2@farm.com");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    long accepted = ApplicationFixture.insert(jdbc, job, worker1, "ACCEPTED");
    long applied = ApplicationFixture.insert(jdbc, job, worker2, "APPLIED");
    List<Long> ids = List.of(accepted, applied);

    assertThatThrownBy(() ->
            LockedRows.requireAll(
                ids, applicationMapper.finishLocked(ids, ApplicationStatus.COMPLETED, NOW)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(status("job_application", accepted)).isEqualTo("COMPLETED");
    assertThat(status("job_application", applied)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[BAT-01] attendLocked는 PENDING이 아닌 근무를 바꾸지 않아 바뀐 행 수가 부족하고 requireAll이 예외를 던진다")
  void attendLockedChecksStatusAndCount() {
    long poster = member("lwg-attend-poster@farm.com");
    long worker = member("lwg-attend-worker@farm.com");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    long application = ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    LocalDate pendingDate = LocalDate.of(2031, 4, 2);
    LocalDate attendedDate = LocalDate.of(2031, 4, 3);
    WorkScheduleFixture.pending(jdbc, application, worker, pendingDate);
    WorkScheduleFixture.attended(jdbc, application, worker, attendedDate, "POSTER");
    long pending = WorkScheduleFixture.idOf(jdbc, application, pendingDate);
    long attended = WorkScheduleFixture.idOf(jdbc, application, attendedDate);
    List<Long> ids = List.of(pending, attended);

    assertThatThrownBy(() -> LockedRows.requireAll(ids, applicationMapper.attendLocked(ids, NOW)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(checkedAt(pending)).isEqualTo(NOW);
    assertThat(checkedAt(attended)).isEqualTo(LocalDateTime.of(2031, 3, 30, 18, 0));
  }

  @Test
  @DisplayName("[BAT-01] closeLocked는 OPEN이 아닌 공고를 바꾸지 않아 바뀐 행 수가 부족하고 requireAll이 예외를 던진다")
  void closeLockedChecksStatusAndCount() {
    long poster = member("lwg-close-poster@farm.com");
    long open = JobFixture.insert(jdbc, poster, "OPEN");
    long closed = JobFixture.insert(jdbc, poster, "CLOSED");
    List<Long> ids = List.of(open, closed);

    assertThatThrownBy(() -> LockedRows.requireAll(ids, jobMapper.closeLocked(ids, NOW)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(status("job_post", open)).isEqualTo("CLOSED");
    assertThat(status("job_post", closed)).isEqualTo("CLOSED");
    assertThat(updatedAt("job_post", closed)).isEqualTo(LocalDateTime.of(2031, 3, 1, 9, 0));
  }

  @Test
  @DisplayName("[BAT-01] completeLocked는 CLOSED가 아닌 공고를 바꾸지 않아 바뀐 행 수가 부족하고 requireAll이 예외를 던진다")
  void completeLockedChecksStatusAndCount() {
    long poster = member("lwg-complete-poster@farm.com");
    long closed = JobFixture.insert(jdbc, poster, "CLOSED");
    long open = JobFixture.insert(jdbc, poster, "OPEN");
    List<Long> ids = List.of(closed, open);

    assertThatThrownBy(() -> LockedRows.requireAll(ids, jobMapper.completeLocked(ids, NOW)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(status("job_post", closed)).isEqualTo("COMPLETED");
    assertThat(status("job_post", open)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[BAT-01] updateGradeLocked는 새 등급과 같은 행을 바꾸지 않아 바뀐 행 수가 부족하고 requireAll이 예외를 던진다")
  void updateGradeLockedChecksStatusAndCount() {
    long changed = member("lwg-grade-changed@farm.com");
    long unchanged = member("lwg-grade-unchanged@farm.com");
    jdbc.update("UPDATE member SET grade_code = 'GOOD' WHERE id = ?", unchanged);
    jdbc.update("UPDATE member SET updated_at = ? WHERE id = ?", NOW.minusDays(1), unchanged);
    List<Long> ids = List.of(changed, unchanged);

    assertThatThrownBy(
            () -> LockedRows.requireAll(ids, memberMapper.updateGradeLocked(ids, "GOOD", NOW)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(grade(changed)).isEqualTo("GOOD");
    assertThat(grade(unchanged)).isEqualTo("GOOD");
    assertThat(updatedAt("member", unchanged)).isEqualTo(NOW.minusDays(1));
  }

  @Test
  @DisplayName(
      "[BAT-01] cancelBySystemLocked는 OFFERED가 아닌 제안을 바꾸지 않아 바뀐 행 수가 부족하고 requireAll이 예외를 던진다")
  void cancelBySystemLockedChecksStatusAndCount() {
    long poster = member("lwg-offer-poster@farm.com");
    long worker = member("lwg-offer-worker@farm.com");
    long job1 = JobFixture.insert(jdbc, poster, "OPEN");
    long job2 = JobFixture.insert(jdbc, poster, "OPEN");
    long offered = JobOfferFixture.insert(jdbc, job1, null, poster, worker, "OFFERED");
    long accepted = JobOfferFixture.insert(jdbc, job2, null, poster, worker, "ACCEPTED");
    List<Long> ids = List.of(offered, accepted);

    assertThatThrownBy(
            () -> LockedRows.requireAll(ids, jobOfferMapper.cancelBySystemLocked(ids, NOW)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(status("job_offer", offered)).isEqualTo("CANCELED");
    assertThat(status("job_offer", accepted)).isEqualTo("ACCEPTED");
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
  }

  private String status(String table, long id) {
    return jdbc.queryForObject("SELECT status FROM " + table + " WHERE id = ?", String.class, id);
  }

  private String grade(long id) {
    return jdbc.queryForObject("SELECT grade_code FROM member WHERE id = ?", String.class, id);
  }

  private LocalDateTime checkedAt(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT checked_at FROM work_schedule WHERE id = ?", LocalDateTime.class, scheduleId);
  }

  private LocalDateTime updatedAt(String table, long id) {
    return jdbc.queryForObject(
        "SELECT updated_at FROM " + table + " WHERE id = ?", LocalDateTime.class, id);
  }
}
