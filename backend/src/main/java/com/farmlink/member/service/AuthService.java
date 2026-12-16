package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

  private static final String BAD_CREDENTIALS = "이메일 또는 비밀번호가 올바르지 않습니다.";

  private final MemberMapper mapper;
  private final MemberService memberService;
  private final PasswordEncoder passwordEncoder;

  private final LoginAttemptRecorder recorder;
  private final Clock clock;
  private final String timingEqualizerHash;

  public AuthService(
      MemberMapper mapper,
      MemberService memberService,
      PasswordEncoder passwordEncoder,
      LoginAttemptRecorder recorder,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.passwordEncoder = passwordEncoder;
    this.recorder = recorder;
    this.clock = clock;
    this.timingEqualizerHash = passwordEncoder.encode("timing-equalizer-0");
  }

  public MemberMe login(LoginRequest request) {
    Member member = mapper.findByEmail(request.email());
    if (member == null || member.getStatus() == MemberStatus.WITHDRAWN) {
      passwordEncoder.matches(request.password(), timingEqualizerHash);
      throw badCredentials();
    }
    if (isLocked(member)) {
      throw new BusinessException(ErrorCode.LOGIN_LOCKED);
    }
    boolean passwordMatches = passwordEncoder.matches(request.password(), member.getPassword());
    if (passwordMatches
        && member.getLoginFailCount() == 0
        && member.getLoginLockedUntil() == null) {
      if (member.getStatus() == MemberStatus.SUSPENDED) {
        throw new BusinessException(ErrorCode.ACCOUNT_SUSPENDED);
      }
    } else {
      recorder.record(member.getId(), passwordMatches);
    }
    return memberService.toMemberMe(member);
  }

  private boolean isLocked(Member member) {
    return member.getLoginLockedUntil() != null
        && member
            .getLoginLockedUntil()
            .isAfter(LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
  }

  static BusinessException badCredentials() {
    return new BusinessException(ErrorCode.UNAUTHORIZED, BAD_CREDENTIALS);
  }
}
