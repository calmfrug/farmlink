package com.farmlink.fakea.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class ServiceStampingTime {

  private final Clock clock;
  private final TimeSink sink;

  public ServiceStampingTime(Clock clock, TimeSink sink) {
    this.clock = clock;
    this.sink = sink;
  }

  public void stamp() {
    sink.save(LocalDateTime.now(clock));
  }

  public boolean isPast(LocalDate day) {
    return day.isBefore(LocalDate.now(clock));
  }
}
