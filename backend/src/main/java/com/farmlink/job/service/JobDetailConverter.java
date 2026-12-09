package com.farmlink.job.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobSummaryRow;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.dto.JobFileItem;
import com.farmlink.job.dto.JobPosterSummary;
import com.farmlink.job.dto.JobSummary;
import com.farmlink.job.dto.MyApplicationRef;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class JobDetailConverter {

  private final ApplicationActivityChecker activityChecker;

  public JobDetailConverter(ObjectProvider<ApplicationActivityChecker> activityChecker) {
    this.activityChecker = activityChecker.getIfAvailable(NoApplicationActivityChecker::new);
  }

  JobDetail toPosterView(JobDetailRow row, List<LocalDate> workDates) {
    return toDetail(row, workDates, List.of(), true, null);
  }

  JobDetail toDetail(
      JobDetailRow row,
      List<LocalDate> workDates,
      List<JobFileItem> files,
      boolean ownerOrAdmin,
      Long myApplicantId) {
    MyApplicationRef myApplication =
        myApplicantId == null
            ? null
            : activityChecker.findLatestOf(row.id(), myApplicantId).orElse(null);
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
        files.isEmpty() ? null : files.get(0).id(),
        row.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime(),
        null,
        null,
        row.address(),
        row.startTime(),
        row.endTime(),
        row.description(),
        workDates,
        files,
        new JobPosterSummary(row.posterId(), row.posterName(), row.posterGradeCode(), null, 0),
        ownerOrAdmin ? row.rejectReason() : null,
        ownerOrAdmin ? row.cancelReason() : null,
        myApplication,
        ownerOrAdmin ? activityChecker.hasActiveApplication(row.id()) : null);
  }

  JobSummary toSearchSummary(JobSummaryRow row) {
    return toSummary(row, null, null);
  }

  JobSummary toMineSummary(JobSummaryRow row, Set<Long> jobIdsWithApplication) {
    boolean editable = isEditable(row.status());
    return toSummary(row, editable, editable && !jobIdsWithApplication.contains(row.id()));
  }

  private JobSummary toSummary(JobSummaryRow row, Boolean editable, Boolean deletable) {
    return new JobSummary(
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
        row.workDayCount(),
        row.dailyWage(),
        row.headcount(),
        row.headcount() - row.acceptedCount(),
        row.status(),
        row.posterId(),
        row.posterName(),
        row.posterGradeCode(),
        null,
        row.thumbnailFileId(),
        row.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime(),
        editable,
        deletable);
  }

  private static boolean isEditable(JobStatus status) {
    return status == JobStatus.PENDING || status == JobStatus.REJECTED || status == JobStatus.OPEN;
  }
}
