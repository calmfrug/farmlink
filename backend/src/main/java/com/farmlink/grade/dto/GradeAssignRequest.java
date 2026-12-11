package com.farmlink.grade.dto;

import java.time.LocalDate;

public record GradeAssignRequest(String gradeCode, String reason, LocalDate lockedUntil) {}
