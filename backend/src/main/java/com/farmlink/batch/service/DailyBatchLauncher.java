package com.farmlink.batch.service;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchLauncher {

  public static final String JOB_NAME = "dailyJob";
  public static final String TARGET_DATE = "targetDate";
  public static final String RERUN = "rerun";

  public BatchExecutionItem run(LocalDate targetDate) {
    return new BatchExecutionItem(0L, targetDate, null, null, null, List.of());
  }

  public PageResponse<BatchExecutionItem> listExecutions(PageRequest page) {
    return PageResponse.of(List.of(), page, 0);
  }
}
