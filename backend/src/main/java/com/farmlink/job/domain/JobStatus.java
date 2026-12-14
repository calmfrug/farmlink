package com.farmlink.job.domain;

public enum JobStatus {
  OPEN,
  CLOSED,
  COMPLETED,
  CANCELED,
  HIDDEN;

  public boolean isEditable() {
    return this == OPEN;
  }
}
