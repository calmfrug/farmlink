package com.farmlink.weather.domain;

import com.farmlink.job.domain.AlertReason;
import com.farmlink.job.domain.Precipitation;
import com.farmlink.job.dto.WeatherDay;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class WeatherSummary {

  private static final int WINDOW_HOURS = 8;
  private static final int POP_THRESHOLD = 60;
  private static final BigDecimal WIND_THRESHOLD = new BigDecimal("9.0");
  private static final int HEAT_THRESHOLD = 33;
  private static final int COLD_THRESHOLD = -10;

  private WeatherSummary() {}

  public static LocalDateTime windowStart(LocalDate workDate, LocalTime startTime) {
    return workDate.atTime(startTime);
  }

  public static LocalDateTime windowEnd(LocalDate workDate, LocalTime startTime) {
    LocalDateTime eightHoursLater = workDate.atTime(startTime).plusHours(WINDOW_HOURS);
    LocalDateTime midnight = workDate.plusDays(1).atStartOfDay();
    return eightHoursLater.isBefore(midnight) ? eightHoursLater : midnight;
  }

  public static Optional<WeatherDay> summarize(
      LocalDate workDate, LocalTime startTime, List<WeatherForecastRow> rows) {
    LocalDateTime start = windowStart(workDate, startTime);
    LocalDateTime end = windowEnd(workDate, startTime);
    List<WeatherForecastRow> inWindow =
        rows.stream()
            .filter(row -> !row.fcstAt().isBefore(start) && row.fcstAt().isBefore(end))
            .toList();
    if (inWindow.isEmpty()) {
      return Optional.empty();
    }
    Integer tempMin =
        inWindow.stream()
            .map(WeatherForecastRow::tmp)
            .filter(Objects::nonNull)
            .min(Integer::compare)
            .orElse(null);
    Integer tempMax =
        inWindow.stream()
            .map(WeatherForecastRow::tmp)
            .filter(Objects::nonNull)
            .max(Integer::compare)
            .orElse(null);
    Integer popMax =
        inWindow.stream()
            .map(WeatherForecastRow::pop)
            .filter(Objects::nonNull)
            .max(Integer::compare)
            .orElse(null);
    BigDecimal windMax =
        inWindow.stream()
            .map(WeatherForecastRow::wsd)
            .filter(Objects::nonNull)
            .max(BigDecimal::compareTo)
            .orElse(null);
    Precipitation precipitation =
        inWindow.stream()
            .filter(row -> row.pty() != null && row.pty() != 0)
            .min(Comparator.comparing(WeatherForecastRow::fcstAt))
            .map(row -> Precipitation.fromPty(row.pty()))
            .orElse(Precipitation.NONE);
    List<AlertReason> alerts = new ArrayList<>();
    if (inWindow.stream()
        .anyMatch(row ->
            row.pty() != null
                && row.pty() != 0
                && row.pop() != null
                && row.pop() >= POP_THRESHOLD)) {
      alerts.add(AlertReason.RAIN_SNOW);
    }
    if (inWindow.stream()
        .map(WeatherForecastRow::wsd)
        .filter(Objects::nonNull)
        .anyMatch(wsd -> wsd.compareTo(WIND_THRESHOLD) >= 0)) {
      alerts.add(AlertReason.WIND);
    }
    if (inWindow.stream()
        .map(WeatherForecastRow::tmp)
        .filter(Objects::nonNull)
        .anyMatch(tmp -> tmp >= HEAT_THRESHOLD)) {
      alerts.add(AlertReason.HEAT);
    }
    if (inWindow.stream()
        .map(WeatherForecastRow::tmp)
        .filter(Objects::nonNull)
        .anyMatch(tmp -> tmp <= COLD_THRESHOLD)) {
      alerts.add(AlertReason.COLD);
    }
    return Optional.of(
        new WeatherDay(workDate, tempMin, tempMax, popMax, precipitation, windMax, alerts));
  }
}
