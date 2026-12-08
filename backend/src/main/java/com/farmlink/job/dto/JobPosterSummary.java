package com.farmlink.job.dto;

public record JobPosterSummary(
    Long id, String name, String gradeCode, Double avgRating, int completedCount) {}
