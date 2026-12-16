package com.farmlink.member.domain;

import java.time.LocalDate;

public record MemberGradeLock(
    Long id,
    MemberType memberType,
    MemberStatus status,
    String gradeCode,
    LocalDate gradeLockedUntil) {}
