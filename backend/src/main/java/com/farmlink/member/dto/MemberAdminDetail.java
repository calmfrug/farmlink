package com.farmlink.member.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record MemberAdminDetail(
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
    @Schema(nullable = true) OffsetDateTime withdrawnAt,
    @Schema(nullable = true) OffsetDateTime passwordResetRequestedAt,
    @Schema(nullable = true) OffsetDateTime termsAgreedAt,
    @Schema(nullable = true) OffsetDateTime privacyAgreedAt,
    @Schema(requiredMode = REQUIRED) int loginFailCount,
    @Schema(nullable = true) OffsetDateTime loginLockedUntil,
    @Schema(requiredMode = REQUIRED) int otpFailCount,
    @Schema(nullable = true) OffsetDateTime otpLockedUntil,
    @Schema(nullable = true) MemberActivity activity) {

  public static MemberAdminDetail of(
      MemberMe me,
      OffsetDateTime withdrawnAt,
      OffsetDateTime passwordResetRequestedAt,
      OffsetDateTime termsAgreedAt,
      OffsetDateTime privacyAgreedAt,
      int loginFailCount,
      OffsetDateTime loginLockedUntil,
      int otpFailCount,
      OffsetDateTime otpLockedUntil,
      MemberActivity activity) {
    return new MemberAdminDetail(
        me.id(),
        me.email(),
        me.name(),
        me.phone(),
        me.regionCode(),
        me.regionName(),
        me.memberType(),
        me.status(),
        me.gradeCode(),
        me.gradeName(),
        me.gradeLockedUntil(),
        me.createdAt(),
        withdrawnAt,
        passwordResetRequestedAt,
        termsAgreedAt,
        privacyAgreedAt,
        loginFailCount,
        loginLockedUntil,
        otpFailCount,
        otpLockedUntil,
        activity);
  }
}
