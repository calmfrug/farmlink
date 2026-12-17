package com.farmlink.job.service;

import com.farmlink.job.dto.WeatherDay;
import java.util.List;

final class NoJobWeatherProvider implements JobWeatherProvider {

  @Override
  public List<WeatherDay> daysOf(Long jobPostId) {
    return List.of();
  }
}
