package com.farmlink.member.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record MemberMe(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String email,
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(nullable = true) String phone,
    @Schema(nullable = true) String regionCode,
    @Schema(nullable = true) String regionName,
    @Schema(requiredMode = REQUIRED) MemberType memberType,
    @Schema(requiredMode = REQUIRED) MemberStatus status,
    @Schema(nullable = true) String gradeCode,
    @Schema(nullable = true) String gradeName,
    @Schema(nullable = true) LocalDate gradeLockedUntil,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(requiredMode = REQUIRED) boolean passwordChangeRequired,
    @Schema(requiredMode = REQUIRED) boolean otpSetupRequired) {}
