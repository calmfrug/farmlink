package com.farmlink.batch.service;

import com.farmlink.admin.service.AdminStatsService;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.job.service.JobService;
import com.farmlink.seeker.service.JobOfferService;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.weather.domain.ForecastCollection;
import com.farmlink.weather.service.WeatherService;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchTasks {

  private final JobService jobService;
  private final ApplicationService applicationService;
  private final AdminStatsService adminStatsService;
  private final JobOfferService jobOfferService;
  private final SeekerPostService seekerPostService;
  private final WeatherService weatherService;
  private final Clock clock;

  public DailyBatchTasks(
      JobService jobService,
      ApplicationService applicationService,
      AdminStatsService adminStatsService,
      JobOfferService jobOfferService,
      SeekerPostService seekerPostService,
      WeatherService weatherService,
      Clock clock) {
    this.seekerPostService = seekerPostService;
    this.jobService = jobService;
    this.applicationService = applicationService;
    this.adminStatsService = adminStatsService;
    this.jobOfferService = jobOfferService;
    this.weatherService = weatherService;
    this.clock = clock;
  }

  public long closeRecruiting(LocalDate targetDate) {
    return (long) jobService.closeExpired(targetDate)
        + applicationService.cancelAppliedOfStartedJobs(targetDate)
        + jobOfferService.cancelOfferedOfStartedJobs(targetDate);
  }

  public long expireApplications(LocalDate targetDate) {
    return applicationService.expireUnanswered(targetDate);
  }

  public long noticeAttendance(LocalDate targetDate) {
    return applicationService.noticeAutoAttendance(targetDate);
  }

  public long completePosts(LocalDate targetDate) {
    return jobService.completeFinished(targetDate);
  }

  public long restoreBlinds(LocalDate targetDate) {
    return (long) jobService.restoreExpiredBlinds(targetDate)
        + seekerPostService.restoreExpiredBlinds(targetDate);
  }

  public long remindWork(LocalDate targetDate) {
    return applicationService.remindWork(targetDate);
  }

  public long stats(LocalDate targetDate) {
    return adminStatsService.aggregate(targetDate);
  }

  public ForecastCollection collectWeather() {
    return weatherService.collect(LocalDate.now(clock));
  }

  public long alertWeather(LocalDate targetDate) {
    return weatherService.alert(LocalDate.now(clock));
  }
}
