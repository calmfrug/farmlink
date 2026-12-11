package com.farmlink.grade.dto;

public record GradeChangeResult(
    Long memberId, Outcome outcome, String beforeGrade, String afterGrade) {

  public enum Outcome {
    SKIPPED,
    UNCHANGED,
    CHANGED
  }

  public static GradeChangeResult skipped(Long memberId) {
    return new GradeChangeResult(memberId, Outcome.SKIPPED, null, null);
  }
}
