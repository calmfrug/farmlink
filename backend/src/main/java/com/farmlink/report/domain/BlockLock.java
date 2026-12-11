package com.farmlink.report.domain;

import java.time.LocalDateTime;

public record BlockLock(Long id, LocalDateTime releasedAt) {

  public boolean active() {
    return releasedAt == null;
  }
}
