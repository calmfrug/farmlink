package com.farmlink.admin.service;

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

  public List<StatsRow> getStats(StatsRequest request) {
    return List.of();
  }
}
