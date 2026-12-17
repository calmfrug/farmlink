package com.farmlink.job.service;

import com.farmlink.job.dto.WeatherDay;
import java.util.List;

public interface JobWeatherProvider {

  List<WeatherDay> daysOf(Long jobPostId);
}
