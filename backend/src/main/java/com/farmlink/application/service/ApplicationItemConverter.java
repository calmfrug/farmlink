package com.farmlink.application.service;

import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.dto.ApplicationApplicantSummary;
import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.dto.ApplicationJobSummary;
import com.farmlink.application.dto.ApplicationPosterSummary;
import com.farmlink.common.config.ClockConfig;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;

@Component
public class ApplicationItemConverter {

  public ApplicationItem toWorkerItem(ApplicationRow row) {
    return toItem(row, new ApplicationPosterSummary(row.posterId(), row.posterName()), null);
  }

  public ApplicationItem toPosterItem(ApplicationRow row) {
    return toItem(
        row,
        null,
        new ApplicationApplicantSummary(
            row.applicantId(), row.applicantName(), row.applicantGradeCode(), null, 0, 0));
  }

  private ApplicationItem toItem(
      ApplicationRow row, ApplicationPosterSummary poster, ApplicationApplicantSummary applicant) {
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
        new ApplicationJobSummary(
            row.jobId(),
            row.jobTitle(),
            row.jobStatus(),
            row.firstWorkDate(),
            row.lastWorkDate(),
            row.dailyWage()),
        poster,
        applicant,
        false,
        false);
  }

  private static OffsetDateTime offset(LocalDateTime value) {
    return value == null ? null : value.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
