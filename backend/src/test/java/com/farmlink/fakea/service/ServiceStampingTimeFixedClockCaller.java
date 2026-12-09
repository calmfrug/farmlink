package com.farmlink.fakea.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

public class ServiceStampingTimeFixedClockCaller {

  void call(TimeSink sink) {
    ServiceStampingTime service =
        new ServiceStampingTime(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), sink);
    service.stamp();
    service.isPast(LocalDate.EPOCH);
  }
}
