package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.CheckinType;
import com.farmlink.application.domain.DisputeStatus;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.settlement.mapper.SettlementMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SingleRowUpdateGuardTest extends IntegrationTestBase {

  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 1);

  @Autowired ApplicationMapper applicationMapper;
  @Autowired SettlementMapper settlementMapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private long jobId;

  @BeforeEach
  void setUp() {
    posterId = MemberFixture.insert(jdbc, encoder, "srg-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "srg-worker@farm.com", "USER", "ACTIVE");
    jobId = JobFixture.insert(jdbc, posterId, "OPEN");
  }

  @ParameterizedTest
  @CsvSource({"APPLIED, ACCEPTED", "ACCEPTED, APPLIED"})
  @DisplayName("[APP-01] cancel은 넘긴 이전 상태가 아닌 지원을 바꾸지 않고 0을 돌려준다")
  void cancelChecksStatus(String current, ApplicationStatus before) {
    long id = ApplicationFixture.insert(jdbc, jobId, workerId, current);
    Map<String, Object> row = row("job_application", id);

    int updated = applicationMapper.cancel(id, before, CanceledBy.POSTER, NOW, "사유");

    assertUnchanged(updated, "job_application", id, row);
  }

  @Test
  @DisplayName("[APP-02] reject는 APPLIED가 아닌 지원을 바꾸지 않고 0을 돌려준다")
  void rejectChecksStatus() {
    long id = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    Map<String, Object> row = row("job_application", id);

    int updated = applicationMapper.reject(id, NOW, "사유");

    assertUnchanged(updated, "job_application", id, row);
  }

  @Test
  @DisplayName("[APP-02] accept는 APPLIED가 아닌 지원을 바꾸지 않고 0을 돌려준다")
  void acceptChecksStatus() {
    long id = ApplicationFixture.insert(jdbc, jobId, workerId, "CANCELED");
    Map<String, Object> row = row("job_application", id);

    int updated = applicationMapper.accept(id, NOW);

    assertUnchanged(updated, "job_application", id, row);
  }

  @Test
  @DisplayName("[APP-04] finish는 ACCEPTED가 아닌 지원을 바꾸지 않고 0을 돌려준다")
  void finishChecksStatus() {
    long id = ApplicationFixture.insert(jdbc, jobId, workerId, "CANCELED");
    Map<String, Object> row = row("job_application", id);

    int updated = applicationMapper.finish(id, ApplicationStatus.COMPLETED, NOW);

    assertUnchanged(updated, "job_application", id, row);
  }

  @Test
  @DisplayName("[APP-04] markAttendance는 넘긴 이전 출근 상태가 아닌 근무를 바꾸지 않고 0을 돌려준다")
  void markAttendanceChecksAttendance() {
    long id = disputedSchedule();
    Map<String, Object> row = row("work_schedule", id);

    int updated =
        applicationMapper.markAttendance(
            id, Attendance.PENDING, Attendance.ATTENDED, NOW, CheckedBy.POSTER);

    assertUnchanged(updated, "work_schedule", id, row);
  }

  @ParameterizedTest
  @CsvSource({"ATTENDED, POSTER", "NO_SHOW, ADMIN"})
  @DisplayName("[APP-04] (E-21) markDisputed는 구인자가 처리한 NO_SHOW가 아닌 근무를 바꾸지 않고 0을 돌려준다")
  void markDisputedChecksPosterNoShow(Attendance attendance, CheckedBy checkedBy) {
    long id = disputedSchedule();
    applicationMapper.markAttendance(id, Attendance.DISPUTED, attendance, NOW, checkedBy);
    Map<String, Object> row = row("work_schedule", id);

    int updated = applicationMapper.markDisputed(id);

    assertUnchanged(updated, "work_schedule", id, row);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("[APP-04] (E-20) markCheckin은 이미 신고했거나 PENDING이 아닌 근무를 바꾸지 않고 0을 돌려준다")
  void markCheckinChecksPendingAndUnreported(boolean reported) {
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    if (reported) {
      WorkScheduleFixture.reportedPending(jdbc, applicationId, workerId, WORK_DATE, "CODE");
    } else {
      WorkScheduleFixture.noShow(jdbc, applicationId, workerId, WORK_DATE);
    }
    long id = WorkScheduleFixture.idOf(jdbc, applicationId, WORK_DATE);
    Map<String, Object> row = row("work_schedule", id);

    int updated = applicationMapper.markCheckin(id, NOW, CheckinType.SELF);

    assertUnchanged(updated, "work_schedule", id, row);
  }

  @Test
  @DisplayName("[APP-04] (E-21) resolveDispute는 RECEIVED가 아닌 이의를 바꾸지 않고 0을 돌려준다")
  void resolveDisputeChecksStatus() {
    long scheduleId = disputedSchedule();
    long id =
        jdbc.queryForObject(
            "SELECT id FROM attendance_dispute WHERE schedule_id = ?", Long.class, scheduleId);
    applicationMapper.resolveDispute(id, DisputeStatus.DISMISSED, posterId, "기각합니다.", NOW);
    Map<String, Object> row = row("attendance_dispute", id);

    int updated =
        applicationMapper.resolveDispute(
            id, DisputeStatus.ACCEPTED, posterId, "인정합니다.", NOW.plusHours(1));

    assertUnchanged(updated, "attendance_dispute", id, row);
  }

  @Test
  @DisplayName("[PAY-02] markPaid는 UNPAID가 아닌 정산을 바꾸지 않고 0을 돌려준다")
  void markPaidChecksStatus() {
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    long id =
        SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 1, "UNPAID");
    settlementMapper.markPaid(id, NOW);
    Map<String, Object> row = row("settlement", id);

    int updated = settlementMapper.markPaid(id, NOW.plusHours(1));

    assertUnchanged(updated, "settlement", id, row);
  }

  private long disputedSchedule() {
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, WORK_DATE);
    return WorkScheduleFixture.idOf(jdbc, applicationId, WORK_DATE);
  }

  private Map<String, Object> row(String table, long id) {
    return jdbc.queryForMap("SELECT * FROM " + table + " WHERE id = ?", id);
  }

  private void assertUnchanged(int updated, String table, long id, Map<String, Object> before) {
    assertThat(updated).isZero();
    assertThat(row(table, id)).isEqualTo(before);
  }
}
