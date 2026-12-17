package com.farmlink.weather.mapper;

import com.farmlink.weather.domain.ForecastTarget;
import com.farmlink.weather.domain.WeatherForecastRow;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WeatherMapper {
  void upsertAll(@Param("rows") List<WeatherForecastRow> rows);

  LocalDateTime findLatestBaseAt(@Param("nx") int nx, @Param("ny") int ny);

  List<ForecastTarget> findTargets(
      @Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

  void deleteBefore(@Param("cutoff") LocalDateTime cutoff);
}
