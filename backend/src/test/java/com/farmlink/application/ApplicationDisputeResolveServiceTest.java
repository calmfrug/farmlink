package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationDisputeResolveServiceTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDate DAY1 = TODAY.minusDays(4);
  private static final LocalDate DAY2 = TODAY.minusDays(3);
  private static final String COMMENT = "현장 기록을 확인했습니다.";

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private long adminId;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-10) 근무 2일 중 1일 ATTENDED, 1일 DISPUTED인 지원의 이의를 인정하면 지원이 COMPLETED이고 finished_at이 남으며 정산 work_days가 2다")
  void acceptCompletesApplicationWithSettlement() {
    long applicationId = application(List.of(DAY1, DAY2));
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, DAY1, "POSTER");
    long disputeId = disputed(applicationId, DAY2);

    applicationService.resolveDispute(disputeId, adminId, true, COMMENT);

    assertThat(applicationRow(applicationId))
        .containsEntry("status", "COMPLETED")
        .containsEntry("finished_at", LocalDateTime.of(2031, 4, 1, 12, 0));
    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(2);
  }

  @Test
  @DisplayName("[APP-04] (E-10) 근무 1일이 DISPUTED인 지원의 이의를 기각하면 지원이 NO_SHOW이고 정산이 없다")
  void dismissEndsApplicationAsNoShow() {
    long applicationId = application(List.of(DAY2));
    long disputeId = disputed(applicationId, DAY2);

    applicationService.resolveDispute(disputeId, adminId, false, COMMENT);

    assertThat(applicationRow(applicationId)).containsEntry("status", "NO_SHOW");
    assertThat(settlementCount(applicationId)).isZero();
  }

  @Test
  @DisplayName(
      "[APP-04] (E-21) DISPUTED 1일과 앞으로 남은 PENDING 1일이 있는 지원의 이의를 인정하면 지원은 ACCEPTED이고 정산이 없다")
  void acceptWithPendingDayKeepsApplicationAccepted() {
    long applicationId = application(List.of(DAY2, TODAY.plusDays(5)));
    long disputeId = disputed(applicationId, DAY2);
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, TODAY.plusDays(5));

    applicationService.resolveDispute(disputeId, adminId, true, COMMENT);

    assertThat(applicationRow(applicationId))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("finished_at", null);
    assertThat(settlementCount(applicationId)).isZero();
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 자동 출근이 PENDING을 ATTENDED(SYSTEM)로 바꾸고 DISPUTED 1일만 남긴 지원의 이의를 인정하면 지원이 COMPLETED로 끝나고 정산이 생긴다")
  void acceptAfterAutoAttendCompletes() {
    long applicationId = application(List.of(DAY1, DAY2));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, DAY1);
    long disputeId = disputed(applicationId, DAY2);
    applicationService.autoAttend(List.of(applicationId), TODAY);
    assertThat(applicationRow(applicationId)).containsEntry("status", "ACCEPTED");

    applicationService.resolveDispute(disputeId, adminId, true, COMMENT);

    assertThat(applicationRow(applicationId)).containsEntry("status", "COMPLETED");
    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(2);
  }

  private long application(List<LocalDate> workDates) {
    long jobId =
        JobFixture.insert(jdbc, posterId, "CLOSED", LocalDateTime.of(2031, 3, 1, 9, 0), workDates);
    return ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
  }

  private long disputed(long applicationId, LocalDate workDate) {
    WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, workDate);
    return jdbc.queryForObject(
        "SELECT id FROM attendance_dispute WHERE application_id = ?", Long.class, applicationId);
  }

  private Map<String, Object> applicationRow(long applicationId) {
    return jdbc.queryForMap(
        "SELECT status, finished_at FROM job_application WHERE id = ?", applicationId);
  }

  private int settlementCount(long applicationId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM settlement WHERE application_id = ?", Integer.class, applicationId);
  }
}
