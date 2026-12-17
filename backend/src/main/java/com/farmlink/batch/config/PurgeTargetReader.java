package com.farmlink.batch.config;

import com.farmlink.member.service.MemberService;
import java.time.LocalDate;
import java.util.Iterator;
import org.springframework.batch.infrastructure.item.support.AbstractItemCountingItemStreamItemReader;

class PurgeTargetReader extends AbstractItemCountingItemStreamItemReader<Long> {

  private final MemberService memberService;
  private final LocalDate targetDate;
  private Iterator<Long> targets;

  PurgeTargetReader(MemberService memberService, LocalDate targetDate) {
    this.memberService = memberService;
    this.targetDate = targetDate;
    setName("purgeTargetReader");
    setSaveState(false);
  }

  @Override
  protected void doOpen() {
    targets = memberService.findPurgeTargets(targetDate).iterator();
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
