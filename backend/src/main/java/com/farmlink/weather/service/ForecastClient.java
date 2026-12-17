package com.farmlink.weather.service;

import com.farmlink.weather.domain.ForecastRow;
import java.time.LocalDateTime;
import java.util.List;

public interface ForecastClient {
  List<ForecastRow> fetch(int nx, int ny, LocalDateTime baseAt);
}
