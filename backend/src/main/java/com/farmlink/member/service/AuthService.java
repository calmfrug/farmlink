package com.farmlink.member.service;

import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import com.farmlink.member.service.PasswordHasher.Lane;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

  private final MemberMapper mapper;
  private final LoginAttemptService loginAttemptService;
  private final PasswordHasher passwordHasher;
  private final PasswordAttemptLimiter limiter;
  private final String timingEqualizerHash;

  public AuthService(
      MemberMapper mapper,
      LoginAttemptService loginAttemptService,
      PasswordHasher passwordHasher,
      PasswordAttemptLimiter limiter) {
    this.mapper = mapper;
    this.loginAttemptService = loginAttemptService;
    this.passwordHasher = passwordHasher;
    this.limiter = limiter;
    this.timingEqualizerHash = passwordHasher.encode(Lane.LOGIN, "timing-equalizer-0");
  }

  public LoginResult login(LoginRequest request, String clientIp) {
    if (limiter.isLocked(Kind.LOGIN, request.email(), clientIp)) {
      return new LoginResult.Locked();
    }
    LoginResult result = check(request);
    if (result instanceof LoginResult.OtpRequired || result instanceof LoginResult.Locked) {
      return result;
    }
    boolean success =
        !(result instanceof LoginResult.BadCredentials || result instanceof LoginResult.OtpInvalid);
    if (!limiter.record(Kind.LOGIN, request.email(), clientIp, success)) {
      return new LoginResult.Locked();
    }
    return result;
  }

  private LoginResult check(LoginRequest request) {
    Member member = mapper.findByEmail(request.email());
    if (member == null
        || member.getStatus() == MemberStatus.WITHDRAWN
        || !member.getEmail().equals(request.email())) {
      return mismatch(request);
    }
    boolean passwordMatches =
        passwordHasher.matches(Lane.LOGIN, request.password(), member.getPassword());
    return loginAttemptService.settle(member, passwordMatches, request.otp());
  }

  private LoginResult mismatch(LoginRequest request) {
    passwordHasher.matches(Lane.LOGIN, request.password(), timingEqualizerHash);
    return new LoginResult.BadCredentials();
  }
}
