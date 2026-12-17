package com.farmlink.weather.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class ForecastConverter {

  private static final Set<String> SUPPORTED =
      Set.of("TMP", "POP", "PTY", "SKY", "WSD", "PCP", "SNO");
  private static final int MISSING_LIMIT = 900;
  private static final int MAX_TEXT_LENGTH = 20;

  private ForecastConverter() {}

  public static List<WeatherForecastRow> toRows(
      List<ForecastRow> rows, int nx, int ny, LocalDateTime baseAt, LocalDateTime fetchedAt) {
    Map<LocalDateTime, RowBuilder> byFcstAt = new TreeMap<>();
    for (ForecastRow row : rows) {
      if (!SUPPORTED.contains(row.category())) {
        continue;
      }
      RowBuilder builder = byFcstAt.computeIfAbsent(row.fcstAt(), key -> new RowBuilder());
      switch (row.category()) {
        case "TMP" -> builder.tmp = integerValue(row.value());
        case "POP" -> builder.pop = byteValue(row.value());
        case "PTY" -> builder.pty = byteValue(row.value());
        case "SKY" -> builder.sky = byteValue(row.value());
        case "WSD" -> builder.wsd = decimalValue(row.value());
        case "PCP" -> builder.pcp = textValue(row.value());
        case "SNO" -> builder.sno = textValue(row.value());
        default -> {}
      }
    }
    if (byFcstAt.isEmpty()) {
      throw new ForecastException("사용 요소 없음");
    }
    return byFcstAt.entrySet().stream()
        .map(entry -> entry.getValue().build(nx, ny, entry.getKey(), baseAt, fetchedAt))
        .toList();
  }

  private static Integer byteValue(String value) {
    Integer parsed = integerValue(value);
    if (parsed == null) {
      return null;
    }
    if (parsed < Byte.MIN_VALUE || parsed > Byte.MAX_VALUE) {
      throw new ForecastException("TINYINT 범위 초과");
    }
    return parsed;
  }

  private static Integer integerValue(String value) {
    int parsed;
    try {
      parsed = Integer.parseInt(value);
    } catch (NumberFormatException e) {
      throw new ForecastException(e.getClass().getSimpleName());
    }
    return parsed >= MISSING_LIMIT || parsed <= -MISSING_LIMIT ? null : parsed;
  }

  private static BigDecimal decimalValue(String value) {
    BigDecimal parsed;
    try {
      parsed = new BigDecimal(value);
    } catch (NumberFormatException e) {
      throw new ForecastException(e.getClass().getSimpleName());
    }
    BigDecimal limit = BigDecimal.valueOf(MISSING_LIMIT);
    return parsed.compareTo(limit) >= 0 || parsed.compareTo(limit.negate()) <= 0 ? null : parsed;
  }

  private static String textValue(String value) {
    if (value.length() > MAX_TEXT_LENGTH) {
      throw new ForecastException("글자 수 초과");
    }
    return value;
  }

  private static final class RowBuilder {

    private Integer tmp;
    private Integer pop;
    private Integer pty;
    private Integer sky;
    private BigDecimal wsd;
    private String pcp;
    private String sno;

    private WeatherForecastRow build(
        int nx, int ny, LocalDateTime fcstAt, LocalDateTime baseAt, LocalDateTime fetchedAt) {
      return new WeatherForecastRow(
          nx, ny, fcstAt, baseAt, tmp, pop, pty, sky, wsd, pcp, sno, fetchedAt);
    }
  }
}
