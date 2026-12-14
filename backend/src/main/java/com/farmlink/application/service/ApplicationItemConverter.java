package com.farmlink.application.service;

import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ReviewEligibility;
import com.farmlink.application.dto.ApplicationApplicantSummary;
import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.dto.ApplicationJobSummary;
import com.farmlink.application.dto.ApplicationPosterSummary;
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
    return toItem(
        row,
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
            row.dailyWage()),
        poster,
        applicant,
        reviewable,
        reviewWritten);
  }

  private static OffsetDateTime offset(LocalDateTime value) {
    return value == null ? null : value.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
