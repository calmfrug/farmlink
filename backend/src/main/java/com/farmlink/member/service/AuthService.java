package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.mapper.MemberMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

  private static final String BAD_CREDENTIALS = "이메일 또는 비밀번호가 올바르지 않습니다.";

  private final MemberMapper mapper;
  private final MemberService memberService;
  private final PasswordEncoder passwordEncoder;

  private final String timingEqualizerHash;

  public AuthService(
      MemberMapper mapper, MemberService memberService, PasswordEncoder passwordEncoder) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.passwordEncoder = passwordEncoder;
    this.timingEqualizerHash = passwordEncoder.encode("timing-equalizer-0");
  }

  @Transactional(readOnly = true)
  public MemberMe login(LoginRequest request) {
    Member member = mapper.findByEmail(request.email());
    if (member == null || member.getStatus() == MemberStatus.WITHDRAWN) {
      passwordEncoder.matches(request.password(), timingEqualizerHash);
      throw badCredentials();
    }
    if (!passwordEncoder.matches(request.password(), member.getPassword())) {
      throw badCredentials();
    }
    if (member.getStatus() == MemberStatus.SUSPENDED) {
      throw new BusinessException(ErrorCode.ACCOUNT_SUSPENDED);
    }
    return memberService.toMemberMe(member);
  }

  private static BusinessException badCredentials() {
    return new BusinessException(ErrorCode.UNAUTHORIZED, BAD_CREDENTIALS);
  }
}
