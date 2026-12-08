package com.farmlink.fakea.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

public class ServiceRecordingTimeFixedClockCaller {

  void call() {
    new ServiceRecordingTime(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)).record();
  }
}
