package com.farmlink.member.dto;

import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record MemberMe(
    Long id,
    String email,
    String name,
    String phone,
    String regionCode,
    String regionName,
    MemberType memberType,
    MemberStatus status,
    String gradeCode,
    String gradeName,
    LocalDate gradeLockedUntil,
    OffsetDateTime createdAt,
    boolean passwordChangeRequired,
    boolean otpSetupRequired) {}
