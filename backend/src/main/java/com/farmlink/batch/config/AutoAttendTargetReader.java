package com.farmlink.batch.config;

import com.farmlink.application.service.ApplicationService;
import java.time.LocalDate;
import java.util.Iterator;
import org.springframework.batch.infrastructure.item.support.AbstractItemCountingItemStreamItemReader;

class AutoAttendTargetReader extends AbstractItemCountingItemStreamItemReader<Long> {

  private final ApplicationService applicationService;
  private final LocalDate targetDate;
  private Iterator<Long> targets;

  AutoAttendTargetReader(ApplicationService applicationService, LocalDate targetDate) {
    this.applicationService = applicationService;
    this.targetDate = targetDate;
    setName("autoAttendTargetReader");
    setSaveState(false);
  }

  @Override
  protected void doOpen() {
    targets = applicationService.findAutoAttendTargets(targetDate).iterator();
  }

  @Override
  protected Long doRead() {
    return targets.hasNext() ? targets.next() : null;
  }

  @Override
  protected void doClose() {
    targets = null;
  }
}
