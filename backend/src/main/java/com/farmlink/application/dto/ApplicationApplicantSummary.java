package com.farmlink.application.dto;

public record ApplicationApplicantSummary(
    Long id,
    String name,
    String phone,
    String gradeCode,
    Double avgRating,
    int completedCount,
    int noShowCount90d) {}
