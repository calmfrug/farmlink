package com.farmlink.application.service;

import com.farmlink.application.domain.ApplicationPolicy;
import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.ReviewEligibility;
import com.farmlink.application.dto.ApplicationApplicantSummary;
import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.dto.ApplicationJobSummary;
import com.farmlink.application.dto.ApplicationPosterSummary;
import com.farmlink.application.dto.ScheduleItem;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.rating.RatingAverage;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ApplicationItemConverter {

  public ApplicationItem toWorkerItem(
      ApplicationRow row, LocalDate today, List<LocalDate> workDates) {
    return toWorkerItem(row, today, workDates, null);
  }

  public ApplicationItem toWorkerItem(
      ApplicationRow row, LocalDate today, List<LocalDate> workDates, ScheduleItem todaySchedule) {
    return toItem(
        row,
        todaySchedule,
        row.workAddress(),
        new ApplicationPosterSummary(row.posterId(), row.posterName(), row.posterPhone()),
        null,
        row.applicantReviewWritten(),
        ReviewEligibility.mayReview(row.status(), false),
        today,
        workDates);
  }

  public ApplicationItem toPosterItem(
      ApplicationRow row, LocalDate today, List<LocalDate> workDates) {
    return toItem(
        row,
        null,
        null,
        null,
        new ApplicationApplicantSummary(
            row.applicantId(),
            row.applicantName(),
            row.applicantPhone(),
            row.applicantGradeCode(),
            RatingAverage.of(row.applicantRatingSum(), row.applicantReviewCount()),
            row.applicantCompletedCount(),
            row.applicantNoShowCount90d()),
        row.posterReviewWritten(),
        ReviewEligibility.mayReview(row.status(), true),
        today,
        workDates);
  }

  private ApplicationItem toItem(
      ApplicationRow row,
      ScheduleItem todaySchedule,
      String workAddress,
      ApplicationPosterSummary poster,
      ApplicationApplicantSummary applicant,
      boolean reviewWritten,
      boolean mayReview,
      LocalDate today,
      List<LocalDate> workDates) {
    boolean reviewable =
        mayReview && !reviewWritten && ReviewEligibility.isWindowOpen(row.finishedAt(), today);
    return new ApplicationItem(
        row.id(),
        row.status(),
        row.canceledBy(),
        offset(row.appliedAt()),
        responseDeadline(row),
        offset(row.decidedAt()),
        offset(row.acceptedAt()),
        offset(row.canceledAt()),
        offset(row.finishedAt()),
        row.cancelReason(),
        row.rejectReason(),
        workDates,
        new ApplicationJobSummary(
            row.jobId(),
            row.jobTitle(),
            row.jobStatus(),
            row.firstWorkDate(),
            row.lastWorkDate(),
            row.dailyWage(),
            row.hourlyWage(),
            row.startTime(),
            row.endTime(),
            row.restMinutes(),
            row.regionName()),
        todaySchedule,
        workAddress,
        poster,
        applicant,
        reviewable,
        reviewWritten);
  }

  private static LocalDate responseDeadline(ApplicationRow row) {
    if (row.status() != ApplicationStatus.APPLIED || row.waiting()) {
      return null;
    }
    return ApplicationPolicy.responseDeadline(row.appliedAt().toLocalDate(), row.firstWorkDate());
  }

  private static OffsetDateTime offset(LocalDateTime value) {
    return value == null ? null : value.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
