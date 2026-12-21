package com.farmlink.weather.service;

import com.farmlink.job.domain.AlertReason;
import com.farmlink.job.dto.WeatherDay;
import com.farmlink.job.service.JobWeatherProvider;
import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.weather.WeatherProperties;
import com.farmlink.weather.domain.ForecastCollection;
import com.farmlink.weather.domain.ForecastConverter;
import com.farmlink.weather.domain.ForecastException;
import com.farmlink.weather.domain.ForecastTarget;
import com.farmlink.weather.domain.Grid;
import com.farmlink.weather.domain.GridConverter;
import com.farmlink.weather.domain.WeatherAlertTarget;
import com.farmlink.weather.domain.WeatherForecastRow;
import com.farmlink.weather.domain.WeatherJobProfile;
import com.farmlink.weather.domain.WeatherSummary;
import com.farmlink.weather.mapper.WeatherMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WeatherService implements JobWeatherProvider {

  private static final Logger log = LoggerFactory.getLogger(WeatherService.class);
  private static final DateTimeFormatter WORK_DATE_FORMAT = DateTimeFormatter.ofPattern("M/d");
  private static final int MAX_CONSECUTIVE_FAILURES = 5;

  private final WeatherMapper mapper;
  private final ForecastClient client;
  private final WeatherProperties properties;
  private final NotificationService notificationService;
  private final Clock clock;

  public WeatherService(
      WeatherMapper mapper,
      ForecastClient client,
      WeatherProperties properties,
      NotificationService notificationService,
      Clock clock) {
    this.mapper = mapper;
    this.client = client;
    this.properties = properties;
    this.notificationService = notificationService;
    this.clock = clock;
  }

  public ForecastCollection collect(LocalDate today) {
    if (properties.serviceKey() == null || properties.serviceKey().isBlank()) {
      log.info("날씨 예보 수집을 건너뜁니다. 서비스 키가 비어 있습니다.");
      return new ForecastCollection(0, 0);
    }
    List<Map.Entry<Grid, LocalDate>> targets = orderedTargets(today);
    if (targets.size() > properties.maxGrids()) {
      log.warn("날씨 예보 수집 격자가 상한을 넘어 자릅니다. 대상={} 상한={}", targets.size(), properties.maxGrids());
      targets = targets.subList(0, properties.maxGrids());
    }
    LocalDateTime now = LocalDateTime.now(clock);
    LocalDateTime baseAt = GridConverter.latestBaseAt(now);
    int collected = 0;
    int consecutiveFailures = 0;
    boolean stopped = false;
    for (Map.Entry<Grid, LocalDate> target : targets) {
      int nx = target.getKey().nx();
      int ny = target.getKey().ny();
      LocalDateTime latest = mapper.findLatestBaseAt(nx, ny);
      if (latest != null && !latest.isBefore(baseAt)) {
        collected++;
        continue;
      }
      if (stopped) {
        continue;
      }
      List<WeatherForecastRow> rows;
      try {
        rows = ForecastConverter.toRows(client.fetch(nx, ny, baseAt), nx, ny, baseAt, now);
      } catch (ForecastException e) {
        log.warn("날씨 예보 수집 실패 nx={} ny={} 원인={}", nx, ny, e.getMessage());
        consecutiveFailures++;
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
          stopped = true;
          log.warn("날씨 예보 수집이 연속 {}번 실패해 남은 격자를 부르지 않습니다.", MAX_CONSECUTIVE_FAILURES);
        }
        continue;
      }
      consecutiveFailures = 0;
      mapper.upsertAll(rows);
      collected++;
    }
    mapper.deleteBefore(today.atStartOfDay());
    return new ForecastCollection(targets.size(), collected);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int alert(LocalDate today) {
    List<WeatherAlertTarget> targets = mapper.findAlertTargets(today, today.plusDays(2));
    if (targets.isEmpty()) {
      return 0;
    }
    LocalDateTime from = today.atStartOfDay();
    LocalDateTime to = today.plusDays(3).atStartOfDay();
    Map<Grid, List<WeatherForecastRow>> forecasts = new HashMap<>();
    for (WeatherAlertTarget target : targets) {
      Grid grid = gridOf(target.latitude(), target.longitude());
      forecasts.computeIfAbsent(grid, g -> mapper.findForecast(g.nx(), g.ny(), from, to));
    }
    Map<SummaryKey, Optional<WeatherDay>> summaries = new HashMap<>();
    List<NotificationDraft> drafts = new ArrayList<>();
    for (WeatherAlertTarget target : targets) {
      Grid grid = gridOf(target.latitude(), target.longitude());
      Optional<WeatherDay> day =
          summaries.computeIfAbsent(
              new SummaryKey(target.jobPostId(), target.workDate()),
              key ->
                  WeatherSummary.summarize(
                      target.workDate(), target.startTime(), forecasts.get(grid)));
      if (day.isEmpty() || day.get().alerts().isEmpty()) {
        continue;
      }
      String reason =
          day.get().alerts().stream().map(AlertReason::label).collect(Collectors.joining(", "));
      drafts.add(
          new NotificationDraft(
              target.memberId(),
              target.jobPostId(),
              target.applicationId(),
              target.jobTitle(),
              Map.of("workDate", WORK_DATE_FORMAT.format(target.workDate()), "reason", reason),
              target.dedupeKey()));
    }
    notificationService.notifyEach(NotificationType.WEATHER_ALERT, drafts);
    return drafts.size();
  }

  @Override
  public List<WeatherDay> daysOf(Long jobPostId) {
    WeatherJobProfile job = mapper.findJobProfile(jobPostId);
    if (job == null || job.latitude() == null || job.longitude() == null) {
      return List.of();
    }
    List<LocalDate> workDates = mapper.findWorkDates(jobPostId);
    if (workDates.isEmpty()) {
      return List.of();
    }
    Grid grid = gridOf(job.latitude(), job.longitude());
    LocalDateTime from = WeatherSummary.windowStart(workDates.getFirst(), job.startTime());
    LocalDateTime to = WeatherSummary.windowEnd(workDates.getLast(), job.startTime());
    List<WeatherForecastRow> rows = mapper.findForecast(grid.nx(), grid.ny(), from, to);
    List<WeatherDay> result = new ArrayList<>();
    for (LocalDate workDate : workDates) {
      WeatherSummary.summarize(workDate, job.startTime(), rows).ifPresent(result::add);
    }
    return result;
  }

  private static Grid gridOf(BigDecimal latitude, BigDecimal longitude) {
    return GridConverter.toGrid(latitude.doubleValue(), longitude.doubleValue());
  }

  private List<Map.Entry<Grid, LocalDate>> orderedTargets(LocalDate today) {
    Map<Grid, LocalDate> byGrid = new HashMap<>();
    for (ForecastTarget target : mapper.findTargets(today, today.plusDays(2))) {
      Grid grid =
          GridConverter.toGrid(target.latitude().doubleValue(), target.longitude().doubleValue());
      byGrid.merge(
          grid,
          target.workDate(),
          (existing, incoming) -> existing.isBefore(incoming) ? existing : incoming);
    }
    List<Map.Entry<Grid, LocalDate>> ordered = new ArrayList<>(byGrid.entrySet());
    ordered.sort(
        Comparator.comparing((Map.Entry<Grid, LocalDate> entry) -> entry.getValue())
            .thenComparingInt(entry -> entry.getKey().nx())
            .thenComparingInt(entry -> entry.getKey().ny()));
    return ordered;
  }

  private record SummaryKey(Long jobPostId, LocalDate workDate) {}
}
