package com.farmlink.member.service;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.member.domain.TemporaryPasswordGenerator;
import com.farmlink.member.dto.AdminMemberCreateRequest;
import com.farmlink.member.dto.ChangePasswordRequest;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.dto.MemberInputRules;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.dto.TemporaryPassword;
import com.farmlink.member.dto.WithdrawRequest;
import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import com.farmlink.member.service.PasswordHasher.Lane;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class MemberAccountService {

  public record CheckedPasswordChange(String currentHash, String newHash) {}

  private final MemberService memberService;
  private final MemberAdminService memberAdminService;
  private final PasswordHasher passwordHasher;
  private final SignupLimiter signupLimiter;
  private final PasswordAttemptLimiter attemptLimiter;

  public MemberAccountService(
      MemberService memberService,
      MemberAdminService memberAdminService,
      PasswordHasher passwordHasher,
      SignupLimiter signupLimiter,
      PasswordAttemptLimiter attemptLimiter) {
    this.memberService = memberService;
    this.memberAdminService = memberAdminService;
    this.passwordHasher = passwordHasher;
    this.signupLimiter = signupLimiter;
    this.attemptLimiter = attemptLimiter;
  }

  public MemberMe signup(SignupRequest request, String clientIp) {
    LocalDate acquiredDay = signupLimiter.acquire(clientIp);
    boolean signedUp = false;
    try {
      memberService.precheckRegistration(request.email(), request.regionCode());
      MemberMe me =
          memberService.signup(request, passwordHasher.encode(Lane.SIGNUP, request.password()));
      signedUp = true;
      return me;
    } finally {
      if (!signedUp) {
        signupLimiter.release(clientIp, acquiredDay);
      }
    }
  }

  public CheckedPasswordChange checkPasswordChange(
      Long memberId, ChangePasswordRequest request, String clientIp) {
    String currentHash = memberService.getActivePasswordHash(memberId);
    if (!currentPasswordMatches(memberId, request.currentPassword(), currentHash, clientIp)) {
      throw mismatch("currentPassword", "현재 비밀번호가 맞지 않습니다.");
    }
    if (request.newPassword().equals(request.currentPassword())) {
      throw mismatch("newPassword", "현재 비밀번호와 다른 비밀번호를 입력하세요.");
    }
    return new CheckedPasswordChange(
        currentHash, passwordHasher.encode(Lane.SIGNED_IN, request.newPassword()));
  }

  public int changePassword(Long memberId, CheckedPasswordChange checked) {
    return memberService.changePassword(memberId, checked.currentHash(), checked.newHash());
  }

  public void withdraw(Long memberId, WithdrawRequest request, String clientIp) {
    String currentHash = memberService.getActivePasswordHash(memberId);
    if (!currentPasswordMatches(memberId, request.password(), currentHash, clientIp)) {
      throw mismatch("password", MemberInputRules.PASSWORD_MISMATCH_MESSAGE);
    }
    memberService.withdraw(memberId, currentHash);
  }

  public MemberAdminDetail createByAdmin(AdminMemberCreateRequest request, Long adminId) {
    memberService.precheckRegistration(request.email(), request.regionCode());
    return memberAdminService.create(
        request, passwordHasher.encode(Lane.SIGNED_IN, request.password()), adminId);
  }

  public TemporaryPassword issueTemporaryPassword(
      Long memberId, ReasonRequest request, Long adminId) {
    String temporaryPassword = TemporaryPasswordGenerator.generate();
    String email =
        memberAdminService.resetPassword(
            memberId, passwordHasher.encode(Lane.SIGNED_IN, temporaryPassword), request, adminId);
    attemptLimiter.clear(email, memberId);
    return new TemporaryPassword(temporaryPassword);
  }

  private boolean currentPasswordMatches(
      Long memberId, String rawPassword, String hash, String clientIp) {
    String subject = String.valueOf(memberId);
    if (attemptLimiter.isLocked(Kind.CURRENT_PASSWORD, subject, clientIp)) {
      throw new BusinessException(ErrorCode.PASSWORD_LOCKED);
    }
    boolean matches = passwordHasher.matches(Lane.SIGNED_IN, rawPassword, hash);
    if (!matches && !memberService.getActivePasswordHash(memberId).equals(hash)) {
      throw new BusinessException(ErrorCode.CONFLICT_RETRY);
    }
    if (!attemptLimiter.record(Kind.CURRENT_PASSWORD, subject, clientIp, matches)) {
      throw new BusinessException(ErrorCode.PASSWORD_LOCKED);
    }
    return matches;
  }

  private static BusinessException mismatch(String field, String message) {
    return new BusinessException(
        ErrorCode.INVALID_INPUT, message, List.of(new FieldError(field, message)));
  }
}
