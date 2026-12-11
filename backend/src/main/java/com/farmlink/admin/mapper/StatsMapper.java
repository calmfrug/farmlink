package com.farmlink.admin.mapper;

import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface StatsMapper {

  void upsertDaily(
      @Param("statDate") LocalDate statDate, @Param("regionCodes") List<String> regionCodes);
}
