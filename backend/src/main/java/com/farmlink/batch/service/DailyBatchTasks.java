package com.farmlink.batch.service;

import com.farmlink.admin.service.AdminStatsService;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.job.service.JobService;
import java.time.LocalDate;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchTasks {

  private final JobService jobService;
  private final ApplicationService applicationService;
  private final AdminStatsService adminStatsService;

  public DailyBatchTasks(
      JobService jobService,
      ApplicationService applicationService,
      AdminStatsService adminStatsService) {
    this.jobService = jobService;
    this.applicationService = applicationService;
    this.adminStatsService = adminStatsService;
  }

  public long closeRecruiting(LocalDate targetDate) {
    return (long) jobService.closeExpired(targetDate)
        + applicationService.cancelAppliedOfStartedJobs(targetDate);
  }

  public long noticeAttendance(LocalDate targetDate) {
    return applicationService.noticeAutoAttendance(targetDate);
  }

  public long completePosts(LocalDate targetDate) {
    return jobService.completeFinished(targetDate);
  }

  public long stats(LocalDate targetDate) {
    return adminStatsService.aggregate(targetDate);
  }
}
