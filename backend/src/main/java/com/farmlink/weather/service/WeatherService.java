package com.farmlink.weather.service;

import com.farmlink.weather.WeatherProperties;
import com.farmlink.weather.domain.ForecastCollection;
import com.farmlink.weather.domain.ForecastConverter;
import com.farmlink.weather.domain.ForecastException;
import com.farmlink.weather.domain.ForecastTarget;
import com.farmlink.weather.domain.Grid;
import com.farmlink.weather.domain.GridConverter;
import com.farmlink.weather.domain.WeatherForecastRow;
import com.farmlink.weather.mapper.WeatherMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class WeatherService {

  private static final Logger log = LoggerFactory.getLogger(WeatherService.class);

  private final WeatherMapper mapper;
  private final ForecastClient client;
  private final WeatherProperties properties;
  private final Clock clock;

  public WeatherService(
      WeatherMapper mapper, ForecastClient client, WeatherProperties properties, Clock clock) {
    this.mapper = mapper;
    this.client = client;
    this.properties = properties;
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
    for (Map.Entry<Grid, LocalDate> target : targets) {
      int nx = target.getKey().nx();
      int ny = target.getKey().ny();
      LocalDateTime latest = mapper.findLatestBaseAt(nx, ny);
      if (latest != null && !latest.isBefore(baseAt)) {
        collected++;
        continue;
      }
      List<WeatherForecastRow> rows;
      try {
        rows = ForecastConverter.toRows(client.fetch(nx, ny, baseAt), nx, ny, baseAt, now);
      } catch (ForecastException e) {
        log.warn("날씨 예보 수집 실패 nx={} ny={} 원인={}", nx, ny, e.getMessage());
        continue;
      }
      mapper.upsertAll(rows);
      collected++;
    }
    mapper.deleteBefore(today.atStartOfDay());
    return new ForecastCollection(targets.size(), collected);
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
}
