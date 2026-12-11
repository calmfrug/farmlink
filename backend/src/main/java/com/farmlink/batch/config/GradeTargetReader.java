package com.farmlink.batch.config;

import com.farmlink.grade.service.GradeService;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.springframework.batch.infrastructure.item.support.AbstractItemCountingItemStreamItemReader;

class GradeTargetReader extends AbstractItemCountingItemStreamItemReader<Long> {

  static final int PAGE_SIZE = 100;

  private final GradeService gradeService;
  private final LocalDate targetDate;
  private Iterator<Long> page = Collections.emptyIterator();
  private long lastId;

  GradeTargetReader(GradeService gradeService, LocalDate targetDate) {
    this.gradeService = gradeService;
    this.targetDate = targetDate;
    setName("gradeTargetReader");
    setSaveState(false);
  }

  @Override
  protected void doOpen() {
    page = Collections.emptyIterator();
    lastId = 0;
  }

  @Override
  protected Long doRead() {
    if (!page.hasNext()) {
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
