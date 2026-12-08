package com.farmlink.job.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.dto.JobPosterSummary;
import java.time.LocalDate;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class JobDetailConverter {

  private final ApplicationActivityChecker activityChecker;

  public JobDetailConverter(ObjectProvider<ApplicationActivityChecker> activityChecker) {
    this.activityChecker = activityChecker.getIfAvailable(NoApplicationActivityChecker::new);
  }

  JobDetail toPosterView(JobDetailRow row, List<LocalDate> workDates) {
    return new JobDetail(
        row.id(),
        row.title(),
        row.regionCode(),
        row.regionName(),
        row.cropCode(),
        row.cropName(),
        row.workTypeCode(),
        row.workTypeName(),
        row.firstWorkDate(),
        row.lastWorkDate(),
        workDates.size(),
        row.dailyWage(),
        row.headcount(),
        row.headcount() - row.acceptedCount(),
        row.status(),
        row.posterId(),
        row.posterName(),
        row.posterGradeCode(),
        null,
        null,
        row.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime(),
        null,
        null,
        row.address(),
        row.startTime(),
        row.endTime(),
        row.description(),
        workDates,
        List.of(),
        new JobPosterSummary(row.posterId(), row.posterName(), row.posterGradeCode(), null, 0),
        row.rejectReason(),
        row.cancelReason(),
        null,
        activityChecker.hasActiveApplication(row.id()));
  }
}
