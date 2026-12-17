package com.farmlink.batch.config;

import com.farmlink.member.domain.StoredPhone;
import com.farmlink.member.service.PhoneReencryptService;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.springframework.batch.infrastructure.item.support.AbstractItemCountingItemStreamItemReader;

class ReencryptPhoneTargetReader extends AbstractItemCountingItemStreamItemReader<StoredPhone> {

  static final int PAGE_SIZE = 1_000;

  private final PhoneReencryptService service;
  private Iterator<StoredPhone> page = Collections.emptyIterator();
  private long lastId;

  ReencryptPhoneTargetReader(PhoneReencryptService service) {
    this.service = service;
    setName("reencryptPhoneTargetReader");
    setSaveState(false);
  }

  @Override
  protected void doOpen() {
    page = Collections.emptyIterator();
    lastId = 0;
  }

  @Override
  protected StoredPhone doRead() {
    if (!page.hasNext()) {
      List<StoredPhone> targets = service.findTargets(lastId, PAGE_SIZE);
      if (targets.isEmpty()) {
        return null;
      }
      page = targets.iterator();
    }
    StoredPhone target = page.next();
    lastId = target.id();
    return target;
  }

  @Override
  protected void doClose() {
    page = Collections.emptyIterator();
  }
}
