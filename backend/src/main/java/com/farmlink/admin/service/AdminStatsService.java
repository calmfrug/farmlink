package com.farmlink.admin.service;

import com.farmlink.admin.domain.MonthlyStat;
import com.farmlink.admin.dto.StatsRequest;
import com.farmlink.admin.dto.StatsRow;
import com.farmlink.admin.mapper.StatsMapper;
import com.farmlink.common.code.dto.CodeItem;
import com.farmlink.common.code.service.CommonCodeService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminStatsService {

  private static final String REGION = "REGION";

  private final StatsMapper mapper;
  private final CommonCodeService commonCodeService;

  public AdminStatsService(StatsMapper mapper, CommonCodeService commonCodeService) {
    this.mapper = mapper;
    this.commonCodeService = commonCodeService;
  }

  @Transactional
  public int aggregate(LocalDate targetDate) {
    List<String> regionCodes =
        commonCodeService.listAll(REGION).stream().map(CodeItem::code).toList();
    mapper.upsertDaily(targetDate, regionCodes);
    return regionCodes.size();
  }

  @Transactional(readOnly = true)
  public List<StatsRow> getStats(StatsRequest request) {
    if (request.regionCode() != null) {
      commonCodeService.requireActive(REGION, request.regionCode(), "regionCode");
    }
    return mapper.findMonthly(request.from(), request.to(), request.regionCode()).stream()
        .map(AdminStatsService::toRow)
        .toList();
  }

  private static StatsRow toRow(MonthlyStat stat) {
    return new StatsRow(
        stat.month(),
        stat.regionCode(),
        stat.regionName(),
        stat.postedCount(),
        stat.headcountSum(),
        stat.acceptedCount(),
        stat.matchRate(),
        stat.applicationCount(),
        stat.settlementAmount());
  }
}
