package com.farmlink.batch.service;

import java.time.Clock;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchScheduler {

  private final DailyBatchLauncher launcher;
  private final Clock clock;

  public DailyBatchScheduler(DailyBatchLauncher launcher, Clock clock) {
    this.launcher = launcher;
    this.clock = clock;
  }

  public void runYesterday() {}
}
