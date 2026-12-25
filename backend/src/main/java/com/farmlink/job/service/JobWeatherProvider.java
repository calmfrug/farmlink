package com.farmlink.job.service;

import com.farmlink.job.dto.WeatherDay;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public interface JobWeatherProvider {

  List<WeatherDay> daysOf(
      BigDecimal latitude, BigDecimal longitude, LocalTime startTime, List<LocalDate> workDates);
}
