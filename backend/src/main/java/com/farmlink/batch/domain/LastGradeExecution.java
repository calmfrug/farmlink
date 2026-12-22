package com.farmlink.batch.domain;

import java.time.LocalDate;
import org.springframework.batch.core.BatchStatus;

public record LastGradeExecution(LocalDate targetDate, BatchStatus status, long skipCount) {

  public boolean processedAll() {
    return status == BatchStatus.COMPLETED && skipCount == 0;
  }
}
