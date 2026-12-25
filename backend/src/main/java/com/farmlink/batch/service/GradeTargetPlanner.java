package com.farmlink.batch.service;

import com.farmlink.batch.domain.GradeTargetPlan;
import com.farmlink.batch.domain.LastGradeExecution;
import com.farmlink.batch.mapper.BatchExecutionMapper;
import com.farmlink.grade.service.GradeService;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class GradeTargetPlanner {

  private static final Logger log = LoggerFactory.getLogger(GradeTargetPlanner.class);
  private static final DayOfWeek FULL_DAY = DayOfWeek.SUNDAY;

  private final BatchExecutionMapper mapper;
  private final GradeService gradeService;

  public GradeTargetPlanner(BatchExecutionMapper mapper, GradeService gradeService) {
    this.mapper = mapper;
    this.gradeService = gradeService;
  }

  public GradeTargetPlan plan(LocalDate targetDate, long stepExecutionId) {
    LastGradeExecution last = mapper.findLatestGradeBefore(stepExecutionId);
    if (last != null && targetDate.isBefore(last.targetDate())) {
      log.info("등급 산정을 건너뜁니다. 이유=더 늦은 기준일 {}로 산정한 실행이 있음", last.targetDate());
      return GradeTargetPlan.none();
    }
    if (last == null || !last.processedAll()) {
      return full("믿을 수 있는 지난 실행이 없음");
    }
    if (targetDate.equals(last.targetDate())) {
      return full("지난 실행과 같은 기준일");
    }
    if (gradeService.isPolicyChangedAfter(last.targetDate())) {
      return full("등급 정책 변경");
    }
    List<Long> changedIds = gradeService.findChangedTargets(last.targetDate(), targetDate);
    if (!last.targetDate().with(TemporalAdjusters.next(FULL_DAY)).isAfter(targetDate)) {
      log.info("등급 산정 대상: 전체. 이유=주간 대조");
      return GradeTargetPlan.allVerifying(changedIds);
    }
    log.info("등급 산정 대상: 바뀐 회원 {}명", changedIds.size());
    return GradeTargetPlan.only(changedIds);
  }

  private static GradeTargetPlan full(String reason) {
    log.info("등급 산정 대상: 전체. 이유={}", reason);
    return GradeTargetPlan.all();
  }
}
