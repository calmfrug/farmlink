package com.farmlink.admin.mapper;

import com.farmlink.admin.domain.MonthlyStat;
import com.farmlink.admin.domain.PendingCountRow;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface StatsMapper {

  void upsertDaily(
      @Param("statDate") LocalDate statDate, @Param("regionCodes") List<String> regionCodes);

  List<PendingCountRow> countPending();

  List<MonthlyStat> findMonthly(
      @Param("from") LocalDate from,
      @Param("to") LocalDate to,
      @Param("regionCode") String regionCode);
}
