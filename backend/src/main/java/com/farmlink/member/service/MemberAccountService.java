package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.member.dto.ChangePasswordRequest;
import com.farmlink.member.dto.MemberInputRules;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.dto.WithdrawRequest;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class MemberAccountService {

  private final MemberService memberService;
  private final PasswordHasher passwordHasher;

  public MemberAccountService(MemberService memberService, PasswordHasher passwordHasher) {
    this.memberService = memberService;
    this.passwordHasher = passwordHasher;
  }

  public MemberMe signup(SignupRequest request) {
    memberService.precheckSignup(request);
    return memberService.signup(request, passwordHasher.encode(request.password()));
  }

  public void changePassword(Long memberId, ChangePasswordRequest request) {
    String currentHash = memberService.getActivePasswordHash(memberId);
    requireMatch(request.currentPassword(), currentHash, "currentPassword", "현재 비밀번호가 맞지 않습니다.");
    String newHash = passwordHasher.encode(request.newPassword());
    memberService.changePassword(memberId, currentHash, newHash);
  }

  public void withdraw(Long memberId, WithdrawRequest request) {
    String currentHash = memberService.getActivePasswordHash(memberId);
    requireMatch(
        request.password(), currentHash, "password", MemberInputRules.PASSWORD_MISMATCH_MESSAGE);
    memberService.withdraw(memberId, currentHash);
  }

  private void requireMatch(String rawPassword, String hash, String field, String message) {
    if (!passwordHasher.matches(rawPassword, hash)) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT, message, List.of(new FieldError(field, message)));
    }
  }
}
