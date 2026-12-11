package com.farmlink.batch.domain;

import org.springframework.batch.core.BatchStatus;

public enum BatchExecutionStatus {
  STARTED,
  COMPLETED,
  FAILED;

  public static BatchExecutionStatus from(BatchStatus status) {
    return switch (status) {
      case STARTING, STARTED -> STARTED;
      case COMPLETED -> COMPLETED;
      case FAILED, STOPPING, STOPPED, ABANDONED, UNKNOWN -> FAILED;
    };
  }
}
