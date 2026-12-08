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

/** 로그인 판정(API "로그인 판정 순서"). 세션은 컨트롤러가 만든다. 로그인 잠금(MEM-09, P2)은 아직 없다. */
@Service
public class AuthService {

  private static final String BAD_CREDENTIALS = "이메일 또는 비밀번호가 올바르지 않습니다.";

  private final MemberMapper mapper;
  private final MemberService memberService;
  private final PasswordEncoder passwordEncoder;

  /** 없는 이메일도 BCrypt 비교를 한 번 해 응답 시간으로 가입 여부가 드러나지 않게 한다. */
  private final String dummyHash;

  public AuthService(
      MemberMapper mapper, MemberService memberService, PasswordEncoder passwordEncoder) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.passwordEncoder = passwordEncoder;
    this.dummyHash = passwordEncoder.encode("timing-equalizer-0");
  }

  /** 1) 없음·탈퇴 401 → 3) 비밀번호 불일치 401 → 4) 정지 403 → 5) 성공. 401은 모두 같은 문구다. 정지는 비밀번호가 맞을 때만 알려준다. */
  @Transactional(readOnly = true)
  public MemberMe login(LoginRequest request) {
    Member member = mapper.findByEmail(request.email());
    if (member == null || member.getStatus() == MemberStatus.WITHDRAWN) {
      passwordEncoder.matches(request.password(), dummyHash);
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
