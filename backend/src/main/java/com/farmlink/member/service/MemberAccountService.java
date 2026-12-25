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
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class MemberAccountService {

  private final MemberService memberService;
  private final MemberAdminService memberAdminService;
  private final PasswordHasher passwordHasher;
  private final SignupLimiter signupLimiter;

  public MemberAccountService(
      MemberService memberService,
      MemberAdminService memberAdminService,
      PasswordHasher passwordHasher,
      SignupLimiter signupLimiter) {
    this.memberService = memberService;
    this.memberAdminService = memberAdminService;
    this.passwordHasher = passwordHasher;
    this.signupLimiter = signupLimiter;
  }

  public MemberMe signup(SignupRequest request, String clientIp) {
    LocalDate acquiredDay = signupLimiter.acquire(clientIp);
    boolean signedUp = false;
    try {
      memberService.precheckRegistration(request.email(), request.regionCode());
      MemberMe me = memberService.signup(request, passwordHasher.encode(request.password()));
      signedUp = true;
      return me;
    } finally {
      if (!signedUp) {
        signupLimiter.release(clientIp, acquiredDay);
      }
    }
  }

  public int changePassword(Long memberId, ChangePasswordRequest request) {
    String currentHash = memberService.getActivePasswordHash(memberId);
    requireMatch(request.currentPassword(), currentHash, "currentPassword", "현재 비밀번호가 맞지 않습니다.");
    String newHash = passwordHasher.encode(request.newPassword());
    return memberService.changePassword(memberId, currentHash, newHash);
  }

  public void withdraw(Long memberId, WithdrawRequest request) {
    String currentHash = memberService.getActivePasswordHash(memberId);
    requireMatch(
        request.password(), currentHash, "password", MemberInputRules.PASSWORD_MISMATCH_MESSAGE);
    memberService.withdraw(memberId, currentHash);
  }

  public MemberAdminDetail createByAdmin(AdminMemberCreateRequest request, Long adminId) {
    memberService.precheckRegistration(request.email(), request.regionCode());
    return memberAdminService.create(request, passwordHasher.encode(request.password()), adminId);
  }

  public TemporaryPassword issueTemporaryPassword(
      Long memberId, ReasonRequest request, Long adminId) {
    String temporaryPassword = TemporaryPasswordGenerator.generate();
    memberAdminService.resetPassword(
        memberId, passwordHasher.encode(temporaryPassword), request, adminId);
    return new TemporaryPassword(temporaryPassword);
  }

  private void requireMatch(String rawPassword, String hash, String field, String message) {
    if (!passwordHasher.matches(rawPassword, hash)) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT, message, List.of(new FieldError(field, message)));
    }
  }
}
