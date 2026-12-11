package com.farmlink.batch.domain;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import org.springframework.batch.core.BatchStatus;

public record LastDailyExecution(BatchStatus status, long rerun) {

  public long nextRerun() {
    return switch (status) {
      case FAILED, STOPPED -> rerun;
      case COMPLETED, ABANDONED, UNKNOWN -> rerun + 1;
      case STARTING, STARTED, STOPPING -> throw new BusinessException(ErrorCode.INVALID_STATE);
    };
  }
}
