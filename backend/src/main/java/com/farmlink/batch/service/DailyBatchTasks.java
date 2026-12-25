package com.farmlink.batch.service;

import com.farmlink.admin.service.AdminStatsService;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.domain.RowLimitedChunks;
import com.farmlink.job.domain.CloseRecruitingTarget;
import com.farmlink.job.service.JobService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.service.JobOfferService;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.weather.domain.ForecastCollection;
import com.farmlink.weather.service.WeatherService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchTasks {

  private final JobService jobService;
  private final ApplicationService applicationService;
  private final AdminStatsService adminStatsService;
  private final JobOfferService jobOfferService;
  private final SeekerPostService seekerPostService;
  private final WeatherService weatherService;
  private final NotificationService notificationService;
  private final Clock clock;

  public DailyBatchTasks(
      JobService jobService,
      ApplicationService applicationService,
      AdminStatsService adminStatsService,
      JobOfferService jobOfferService,
      SeekerPostService seekerPostService,
      WeatherService weatherService,
      NotificationService notificationService,
      Clock clock) {
    this.seekerPostService = seekerPostService;
    this.jobService = jobService;
    this.applicationService = applicationService;
    this.adminStatsService = adminStatsService;
    this.jobOfferService = jobOfferService;
    this.weatherService = weatherService;
    this.notificationService = notificationService;
    this.clock = clock;
  }

  public List<List<Long>> closeRecruitingChunks(LocalDate targetDate, int maxRows) {
    List<CloseRecruitingTarget> targets = jobService.findCloseRecruitingTargets(targetDate);
    return RowLimitedChunks.split(targets, CloseRecruitingTarget::rowCount, maxRows).stream()
        .map(chunk -> chunk.stream().map(CloseRecruitingTarget::jobPostId).toList())
        .toList();
  }

  public long closeRecruiting(LocalDate targetDate, List<Long> jobIds) {
    int closed = jobService.closeExpired(targetDate, jobIds);
    List<Long> activeJobIds = jobService.idsOfStartedRecruiting(targetDate, jobIds);
    return (long) closed
        + applicationService.cancelAppliedOfStartedJobs(activeJobIds)
        + jobOfferService.cancelOfferedOfStartedJobs(activeJobIds);
  }

  public long noticeAttendance(LocalDate targetDate) {
    return applicationService.noticeAutoAttendance(targetDate);
  }

  public List<List<Long>> completePostsChunks(LocalDate targetDate, int maxRows) {
    List<Long> targets = jobService.findFinishedClosedTargets(targetDate);
    return RowLimitedChunks.split(targets, target -> 1, maxRows);
  }

  public long completePosts(LocalDate targetDate, List<Long> jobIds) {
    return jobService.completeFinished(targetDate, jobIds);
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

  public long purgeNotifications(LocalDate targetDate, int limit) {
    return notificationService.purgeExpired(targetDate, limit);
  }
}
