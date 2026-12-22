package com.farmlink.batch.domain;

import java.util.List;
import java.util.Set;

public record GradeTargetPlan(boolean full, boolean verify, List<Long> changedIds) {

  public static GradeTargetPlan all() {
    return new GradeTargetPlan(true, false, List.of());
  }

  public static GradeTargetPlan allVerifying(List<Long> changedIds) {
    return new GradeTargetPlan(true, true, changedIds);
  }

  public static GradeTargetPlan only(List<Long> changedIds) {
    return new GradeTargetPlan(false, false, changedIds);
  }

  public List<Long> missedAmong(List<Long> gradeChangedIds) {
    if (!verify) {
      return List.of();
    }
    Set<Long> known = Set.copyOf(changedIds);
    return gradeChangedIds.stream().filter(id -> !known.contains(id)).toList();
  }
}
