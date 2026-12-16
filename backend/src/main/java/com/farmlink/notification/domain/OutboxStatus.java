package com.farmlink.notification.domain;

public enum OutboxStatus {
  PENDING,
  SENT,
  SKIPPED,
  FAILED
}
