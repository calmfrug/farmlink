package com.farmlink.batch.domain;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public record GradeTargetPlan(boolean full, boolean verify, Set<Long> changedIds) {

  public static GradeTargetPlan all() {
    return new GradeTargetPlan(true, false, Set.of());
  }

  public static GradeTargetPlan none() {
    return new GradeTargetPlan(false, false, Set.of());
  }

  public static GradeTargetPlan allVerifying(List<Long> changedIds) {
    return new GradeTargetPlan(true, true, new LinkedHashSet<>(changedIds));
  }

  public static GradeTargetPlan only(List<Long> changedIds) {
    return new GradeTargetPlan(false, false, new LinkedHashSet<>(changedIds));
  }

  public List<Long> missedAmong(List<Long> gradeChangedIds) {
    if (!verify) {
      return List.of();
    }
    return gradeChangedIds.stream().filter(id -> !changedIds.contains(id)).toList();
  }
}
