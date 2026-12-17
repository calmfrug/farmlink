package com.farmlink.batch.config;

import com.farmlink.member.domain.StoredHistoryChanges;
import com.farmlink.member.service.HistoryPhoneReencryptService;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.springframework.batch.infrastructure.item.support.AbstractItemCountingItemStreamItemReader;

class ReencryptHistoryPhoneTargetReader
    extends AbstractItemCountingItemStreamItemReader<StoredHistoryChanges> {

  static final int PAGE_SIZE = 1_000;

  private final HistoryPhoneReencryptService service;
  private Iterator<StoredHistoryChanges> page = Collections.emptyIterator();
  private long lastId;

  ReencryptHistoryPhoneTargetReader(HistoryPhoneReencryptService service) {
    this.service = service;
    setName("reencryptHistoryPhoneTargetReader");
    setSaveState(false);
  }

  @Override
  protected void doOpen() {
    page = Collections.emptyIterator();
    lastId = 0;
  }

  @Override
  protected StoredHistoryChanges doRead() {
    if (!page.hasNext()) {
      List<StoredHistoryChanges> targets = service.findTargets(lastId, PAGE_SIZE);
      if (targets.isEmpty()) {
        return null;
      }
      page = targets.iterator();
    }
    StoredHistoryChanges target = page.next();
    lastId = target.id();
    return target;
  }

  @Override
  protected void doClose() {
    page = Collections.emptyIterator();
  }
}
