package com.farmlink.batch.service;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.job.service.JobService;
import java.time.LocalDate;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchTasks {

  private final JobService jobService;
  private final ApplicationService applicationService;

  public DailyBatchTasks(JobService jobService, ApplicationService applicationService) {
    this.jobService = jobService;
    this.applicationService = applicationService;
  }

  public long closeRecruiting(LocalDate targetDate) {
    return (long) jobService.closeExpired(targetDate)
        + applicationService.cancelAppliedOfStartedJobs(targetDate);
  }

  public long autoAttendance(LocalDate targetDate) {
    return 0;
  }

  public long completePosts(LocalDate targetDate) {
    return 0;
  }

  public long grade(LocalDate targetDate) {
    return 0;
  }

  public long stats(LocalDate targetDate) {
    return 0;
  }
}
