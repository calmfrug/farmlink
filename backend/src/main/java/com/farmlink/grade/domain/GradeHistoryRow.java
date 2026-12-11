package com.farmlink.grade.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record GradeHistoryRow(
    Long id,
    String beforeGrade,
    String afterGrade,
    GradeChangeType changeType,
    String reason,
    LocalDate lockedUntil,
    LocalDateTime createdAt) {}
