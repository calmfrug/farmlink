package com.farmlink.fakea.service;

import java.time.Clock;
import java.time.LocalDateTime;

public class ServiceRecordingTime {

  private final Clock clock;

  public ServiceRecordingTime(Clock clock) {
    this.clock = clock;
  }

  public LocalDateTime record() {
    return now();
  }

  public String name() {
    return "fake";
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock);
  }
}
