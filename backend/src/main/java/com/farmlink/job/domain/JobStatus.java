package com.farmlink.job.domain;

public enum JobStatus {
  PENDING,
  REJECTED,
  OPEN,
  CLOSED,
  COMPLETED,
  CANCELED;

  public boolean isEditable() {
    return this == PENDING || this == REJECTED || this == OPEN;
  }
}
