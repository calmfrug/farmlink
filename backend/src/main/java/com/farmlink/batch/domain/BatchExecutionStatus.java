package com.farmlink.batch.domain;

import org.springframework.batch.core.BatchStatus;

public enum BatchExecutionStatus {
  STARTED,
  COMPLETED,
  FAILED;

  public static BatchExecutionStatus from(BatchStatus status) {
    return null;
  }
}
