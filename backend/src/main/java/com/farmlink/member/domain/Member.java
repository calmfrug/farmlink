package com.farmlink.member.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class Member {

  public static final String WITHDRAWN_NAME = "탈퇴회원";
  public static final Duration TEMPORARY_PASSWORD_VALIDITY = Duration.ofHours(24);

  private Long id;
  private String email;
  private String password;
  private int credentialVersion;
  private boolean passwordChangeRequired;
  private LocalDateTime temporaryPasswordExpiresAt;
  private boolean otpEnabled;
  private String name;
  private String phone;
  private String regionCode;
  private String regionName;
  private MemberType memberType;
  private MemberStatus status;
  private String gradeCode;
  private String gradeName;
  private LocalDate gradeLockedUntil;
  private LocalDateTime withdrawnAt;
  private LocalDateTime passwordResetRequestedAt;
  private LocalDateTime termsAgreedAt;
  private LocalDateTime privacyAgreedAt;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Member() {}

  public static Member create(
      MemberType memberType,
      String email,
      String passwordHash,
      String name,
      String phone,
      String regionCode,
      LocalDateTime now) {
    Member member = new Member();
    member.email = email;
    member.password = passwordHash;
    member.name = name;
    member.phone = phone;
    member.regionCode = regionCode;
    member.memberType = memberType;
    member.status = MemberStatus.ACTIVE;
    member.gradeCode = memberType == MemberType.USER ? "SPROUT" : null;
    member.createdAt = now;
    member.updatedAt = now;
    return member;
  }

  public void agreeToTermsAndPrivacy(LocalDateTime agreedAt) {
    termsAgreedAt = agreedAt;
    privacyAgreedAt = agreedAt;
  }

  public void requirePasswordChange() {
    passwordChangeRequired = true;
  }

  public static String withdrawnEmail(Long id) {
    return "withdrawn_" + id + "@deleted.local";
  }

  public static Member newAdmin(
      String email, String passwordHash, boolean passwordChangeRequired, LocalDateTime now) {
    Member member = new Member();
    member.email = email;
    member.password = passwordHash;
    member.name = "관리자";
    member.passwordChangeRequired = passwordChangeRequired;
    member.memberType = MemberType.ADMIN;
    member.status = MemberStatus.ACTIVE;
    member.createdAt = now;
    member.updatedAt = now;
    return member;
  }

  public LocalDateTime getPasswordResetRequestedAt() {
    return passwordResetRequestedAt;
  }

  public Long getId() {
    return id;
  }

  public String getEmail() {
    return email;
  }

  public String getPassword() {
    return password;
  }

  public String getName() {
    return name;
  }

  public String getPhone() {
    return phone;
  }

  public String getRegionCode() {
    return regionCode;
  }

  public String getRegionName() {
    return regionName;
  }

  public MemberType getMemberType() {
    return memberType;
  }

  public MemberStatus getStatus() {
    return status;
  }

  public String getGradeCode() {
    return gradeCode;
  }

  public String getGradeName() {
    return gradeName;
  }

  public LocalDate getGradeLockedUntil() {
    return gradeLockedUntil;
  }

  public boolean isPasswordChangeRequired() {
    return passwordChangeRequired;
  }

  public LocalDateTime getTemporaryPasswordExpiresAt() {
    return temporaryPasswordExpiresAt;
  }

  public boolean isOtpEnabled() {
    return otpEnabled;
  }

  public boolean isOtpSetupRequired(boolean otpRequired) {
    return otpRequired && memberType == MemberType.ADMIN && !otpEnabled;
  }

  public int getCredentialVersion() {
    return credentialVersion;
  }

  public LocalDateTime getWithdrawnAt() {
    return withdrawnAt;
  }

  public LocalDateTime getTermsAgreedAt() {
    return termsAgreedAt;
  }

  public LocalDateTime getPrivacyAgreedAt() {
    return privacyAgreedAt;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public LocalDateTime getUpdatedAt() {
    return updatedAt;
  }
}
