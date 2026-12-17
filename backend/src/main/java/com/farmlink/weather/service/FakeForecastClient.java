package com.farmlink.weather.service;

import com.farmlink.weather.domain.ForecastException;
import com.farmlink.weather.domain.ForecastRow;
import com.farmlink.weather.domain.Grid;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class FakeForecastClient implements ForecastClient {

  private static final int FORECAST_HOURS = 72;

  private final Set<Grid> failingGrids = ConcurrentHashMap.newKeySet();

  public void failFor(int nx, int ny) {
    failingGrids.add(new Grid(nx, ny));
  }

  public void clearFailures() {
    failingGrids.clear();
  }

  @Override
  public List<ForecastRow> fetch(int nx, int ny, LocalDateTime baseAt) {
    if (failingGrids.contains(new Grid(nx, ny))) {
      throw new ForecastException("FakeFailure");
    }
    List<ForecastRow> rows = new ArrayList<>();
    for (int hour = 1; hour <= FORECAST_HOURS; hour++) {
      LocalDateTime fcstAt = baseAt.plusHours(hour);
      rows.add(new ForecastRow("TMP", fcstAt, "20"));
      rows.add(new ForecastRow("POP", fcstAt, "10"));
      rows.add(new ForecastRow("PTY", fcstAt, "0"));
      rows.add(new ForecastRow("SKY", fcstAt, "1"));
      rows.add(new ForecastRow("WSD", fcstAt, "2.0"));
      rows.add(new ForecastRow("PCP", fcstAt, "강수없음"));
      rows.add(new ForecastRow("SNO", fcstAt, "적설없음"));
    }
    return rows;
  }
}
