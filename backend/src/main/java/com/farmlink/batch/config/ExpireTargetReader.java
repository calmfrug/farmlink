package com.farmlink.batch.config;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.service.ApplicationService;
import java.time.LocalDate;
import java.util.Iterator;
import org.springframework.batch.infrastructure.item.support.AbstractItemCountingItemStreamItemReader;

class ExpireTargetReader extends AbstractItemCountingItemStreamItemReader<ExpirableApplication> {

  private final ApplicationService applicationService;
  private final LocalDate targetDate;
  private Iterator<ExpirableApplication> targets;

  ExpireTargetReader(ApplicationService applicationService, LocalDate targetDate) {
    this.applicationService = applicationService;
    this.targetDate = targetDate;
    setName("expireTargetReader");
    setSaveState(false);
  }

  @Override
  protected void doOpen() {
    targets = applicationService.findExpireTargets(targetDate).iterator();
  }

  @Override
  protected ExpirableApplication doRead() {
    return targets.hasNext() ? targets.next() : null;
  }

  @Override
  protected void doClose() {
    targets = null;
  }
}
