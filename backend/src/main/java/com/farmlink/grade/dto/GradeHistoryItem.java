package com.farmlink.grade.dto;

import com.farmlink.grade.domain.GradeChangeType;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record GradeHistoryItem(
    Long id,
    String beforeGrade,
    String afterGrade,
    GradeChangeType changeType,
    String reason,
    LocalDate lockedUntil,
    OffsetDateTime createdAt) {}
