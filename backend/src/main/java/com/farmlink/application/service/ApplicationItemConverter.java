package com.farmlink.application.service;

import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.dto.ApplicationJobSummary;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.job.domain.JobPost;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;

@Component
public class ApplicationItemConverter {

  public ApplicationItem toItem(JobApplication application, JobPost job) {
    return new ApplicationItem(
        application.getId(),
        application.getStatus(),
        application.getCanceledBy(),
        offset(application.getAppliedAt()),
        offset(application.getDecidedAt()),
        offset(application.getAcceptedAt()),
        offset(application.getCanceledAt()),
        offset(application.getFinishedAt()),
        application.getCancelReason(),
        application.getRejectReason(),
        new ApplicationJobSummary(
            job.getId(),
            job.getTitle(),
            job.getStatus(),
            job.getFirstWorkDate(),
            job.getLastWorkDate(),
            job.getDailyWage()),
        null,
        null,
        false,
        false);
  }

  private static OffsetDateTime offset(LocalDateTime value) {
    return value == null ? null : value.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
