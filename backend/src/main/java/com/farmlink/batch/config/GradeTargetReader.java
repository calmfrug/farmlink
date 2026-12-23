package com.farmlink.batch.config;

import com.farmlink.batch.domain.GradeTargetPlan;
import com.farmlink.grade.service.GradeService;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.springframework.batch.infrastructure.item.support.AbstractItemCountingItemStreamItemReader;

class GradeTargetReader extends AbstractItemCountingItemStreamItemReader<Long> {

  static final int PAGE_SIZE = DailyJobConfig.GRADE_CHUNK_SIZE;

  private final GradeService gradeService;
  private final LocalDate targetDate;
  private final GradeTargets targets;
  private Iterator<Long> page = Collections.emptyIterator();
  private boolean full;
  private long lastId;

  GradeTargetReader(GradeService gradeService, LocalDate targetDate, GradeTargets targets) {
    this.gradeService = gradeService;
    this.targetDate = targetDate;
    this.targets = targets;
    setName("gradeTargetReader");
    setSaveState(false);
  }

  @Override
  protected void doOpen() {
    GradeTargetPlan plan = targets.plan();
    full = plan.full();
    page = full ? Collections.emptyIterator() : plan.changedIds().iterator();
    lastId = 0;
  }

  @Override
  protected Long doRead() {
    if (!page.hasNext()) {
      if (!full) {
        return null;
      }
      List<Long> ids = gradeService.findRecalculateTargets(targetDate, lastId, PAGE_SIZE);
      if (ids.isEmpty()) {
        return null;
      }
      page = ids.iterator();
    }
    lastId = page.next();
    return lastId;
  }

  @Override
  protected void doClose() {
    page = Collections.emptyIterator();
  }
}
