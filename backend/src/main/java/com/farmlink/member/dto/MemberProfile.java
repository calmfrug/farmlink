package com.farmlink.member.dto;

public record MemberProfile(
    Long id,
    String name,
    String gradeCode,
    String gradeName,
    Double avgRating,
    int reviewCount,
    int completedCount,
    int noShowCount90d) {}
