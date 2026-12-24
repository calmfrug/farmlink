package com.farmlink.member.service;

import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

  private final MemberMapper mapper;
  private final LoginAttemptService loginAttemptService;
  private final PasswordHasher passwordHasher;
  private final Clock clock;
  private final String timingEqualizerHash;

  public AuthService(
      MemberMapper mapper,
      LoginAttemptService loginAttemptService,
      PasswordHasher passwordHasher,
      Clock clock) {
    this.mapper = mapper;
    this.loginAttemptService = loginAttemptService;
    this.passwordHasher = passwordHasher;
    this.clock = clock;
    this.timingEqualizerHash = passwordHasher.encode("timing-equalizer-0");
  }

  public LoginResult login(LoginRequest request) {
    Member member = mapper.findByEmail(request.email());
    if (member == null || member.getStatus() == MemberStatus.WITHDRAWN) {
      passwordHasher.matches(request.password(), timingEqualizerHash);
      return new LoginResult.BadCredentials();
    }
    if (member.isLoginLocked(LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS))) {
      return new LoginResult.Locked();
    }
    boolean passwordMatches = passwordHasher.matches(request.password(), member.getPassword());
    return loginAttemptService.settle(member, passwordMatches);
  }
}
