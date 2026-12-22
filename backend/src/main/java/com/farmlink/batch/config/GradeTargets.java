package com.farmlink.batch.config;

import com.farmlink.batch.domain.GradeTargetPlan;
import com.farmlink.batch.service.GradeTargetPlanner;
import java.time.LocalDate;

public class GradeTargets {

  private final GradeTargetPlanner planner;
  private final LocalDate targetDate;
  private final long stepExecutionId;
  private GradeTargetPlan plan;

  GradeTargets(GradeTargetPlanner planner, LocalDate targetDate, long stepExecutionId) {
    this.planner = planner;
    this.targetDate = targetDate;
    this.stepExecutionId = stepExecutionId;
  }

  public GradeTargetPlan plan() {
    if (plan == null) {
      plan = planner.plan(targetDate, stepExecutionId);
    }
    return plan;
  }
}
