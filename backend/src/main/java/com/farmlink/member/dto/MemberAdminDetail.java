package com.farmlink.member.dto;

import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record MemberAdminDetail(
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
    OffsetDateTime withdrawnAt,
    OffsetDateTime passwordResetRequestedAt,
    OffsetDateTime termsAgreedAt,
    OffsetDateTime privacyAgreedAt,
    int loginFailCount,
    OffsetDateTime loginLockedUntil,
    int otpFailCount,
    OffsetDateTime otpLockedUntil,
    MemberActivity activity) {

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
