package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.report.domain.ReportDirection;
import com.farmlink.report.domain.ReportStatus;
import com.farmlink.report.domain.ReporterRole;
import com.farmlink.report.dto.PastReport;
import com.farmlink.report.dto.ReportAdminDetail;
import com.farmlink.report.dto.ReportDealing;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReportAdminDetailTest extends IntegrationTestBase {

  @Autowired ReportService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long cId;
  private long adminId;

  @BeforeEach
  void setUp() {
    aId = MemberFixture.insert(jdbc, encoder, "a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "c@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName(
      "[RPT-04] 두 회원이 서로 구인자·작업자였던 지원 2건과 제3자와의 지원 1건이 있을 때 상세 조회하면 dealings는 2건이고 reporterRole·status·noShowDays가 맞다")
  void dealingsBetweenTwoMembers() {
    long asPosterJob = JobFixture.insert(jdbc, aId, "CLOSED");
    long asPoster = ApplicationFixture.insert(jdbc, asPosterJob, bId, "NO_SHOW", at(2031, 3, 20));
    WorkScheduleFixture.noShow(jdbc, asPoster, bId, LocalDate.of(2031, 3, 25));
    WorkScheduleFixture.noShow(jdbc, asPoster, bId, LocalDate.of(2031, 3, 26));
    long asWorkerJob = JobFixture.insert(jdbc, bId, "COMPLETED");
    long asWorker = ApplicationFixture.insert(jdbc, asWorkerJob, aId, "COMPLETED", at(2031, 3, 10));
    WorkScheduleFixture.attended(jdbc, asWorker, aId, LocalDate.of(2031, 3, 15), "POSTER");
    long strangerJob = JobFixture.insert(jdbc, aId, "CLOSED");
    ApplicationFixture.insert(jdbc, strangerJob, cId, "NO_SHOW", at(2031, 3, 22));
    long id = ReportFixture.insert(jdbc, aId, bId, at(2031, 3, 28));

    ReportAdminDetail detail = service.get(id);

    assertThat(detail.dealings())
        .extracting(
            ReportDealing::applicationId,
            ReportDealing::jobPostId,
            ReportDealing::jobTitle,
            ReportDealing::reporterRole,
            ReportDealing::status,
            ReportDealing::noShowDays)
        .containsExactly(
            tuple(
                asPoster,
                asPosterJob,
                "사과 수확 일손",
                ReporterRole.POSTER,
                ApplicationStatus.NO_SHOW,
                2),
            tuple(
                asWorker,
                asWorkerJob,
                "사과 수확 일손",
                ReporterRole.WORKER,
                ApplicationStatus.COMPLETED,
                0));
  }

  @Test
  @DisplayName(
      "[RPT-04] 두 회원 사이의 과거 신고(양방향)와 제3자 신고가 있을 때 상세 조회하면 pastReports는 지금 보는 신고를 빼고 두 회원 사이 신고만 direction과 함께 createdAt 내림차순으로 담는다 (D67)")
  void pastReportsBetweenTwoMembers() {
    long latest =
        ReportFixture.insertProcessed(
            jdbc, aId, bId, "DISMISSED", adminId, at(2031, 3, 8), at(2031, 3, 9));
    long older =
        ReportFixture.insertProcessed(
            jdbc, aId, bId, "ACCEPTED", adminId, at(2031, 3, 1), at(2031, 3, 2));
    long reverse = ReportFixture.insert(jdbc, bId, aId, "ABUSE", null, null, at(2031, 3, 5));
    ReportFixture.insert(jdbc, cId, aId, at(2031, 3, 6));
    ReportFixture.insert(jdbc, aId, cId, at(2031, 3, 7));
    long id = ReportFixture.insert(jdbc, aId, bId, at(2031, 3, 10));

    ReportAdminDetail detail = service.get(id);

    assertThat(detail.pastReports())
        .extracting(
            PastReport::id,
            PastReport::direction,
            PastReport::reasonType,
            PastReport::reasonName,
            PastReport::status)
        .containsExactly(
            tuple(
                latest,
                ReportDirection.REPORTER_TO_TARGET,
                "NO_SHOW",
                "노쇼",
                ReportStatus.DISMISSED),
            tuple(
                reverse, ReportDirection.TARGET_TO_REPORTER, "ABUSE", "폭언", ReportStatus.RECEIVED),
            tuple(
                older, ReportDirection.REPORTER_TO_TARGET, "NO_SHOW", "노쇼", ReportStatus.ACCEPTED));
    assertThat(detail.pastReports().get(1).createdAt().toString())
        .isEqualTo("2031-03-05T09:00+09:00");
  }

  @Test
  @DisplayName(
      "[RPT-04] appliedAt이 다른 두 회원 사이 지원 3건(id 순서와 appliedAt 순서가 다름)을 상세 조회하면 dealings는 appliedAt 내림차순이다 (D67)")
  void dealingsNewestAppliedFirst() {
    long middle = applicationOfB("CANCELED", at(2031, 3, 15));
    long newest = applicationOfB("REJECTED", at(2031, 3, 20));
    long oldest = applicationOfB("COMPLETED", at(2031, 3, 10));
    long id = ReportFixture.insert(jdbc, aId, bId, at(2031, 3, 28));

    ReportAdminDetail detail = service.get(id);

    assertThat(detail.dealings())
        .extracting(ReportDealing::applicationId)
        .containsExactly(newest, middle, oldest);
    assertThat(detail.dealings().get(0).appliedAt().toString()).isEqualTo("2031-03-20T09:00+09:00");
  }

  private long applicationOfB(String status, LocalDateTime appliedAt) {
    long jobId = JobFixture.insert(jdbc, aId, "CLOSED");
    return ApplicationFixture.insert(jdbc, jobId, bId, status, appliedAt);
  }

  private static LocalDateTime at(int year, int month, int day) {
    return LocalDateTime.of(year, month, day, 9, 0);
  }
}
