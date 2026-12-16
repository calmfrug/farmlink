package com.farmlink.member.service;

import com.farmlink.member.LoginLockProperties;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

  private final MemberMapper mapper;
  private final MemberService memberService;
  private final PasswordEncoder passwordEncoder;

  private final LoginLockProperties properties;
  private final Clock clock;
  private final String timingEqualizerHash;

  public AuthService(
      MemberMapper mapper,
      MemberService memberService,
      PasswordEncoder passwordEncoder,
      LoginLockProperties properties,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.passwordEncoder = passwordEncoder;
    this.properties = properties;
    this.clock = clock;
    this.timingEqualizerHash = passwordEncoder.encode("timing-equalizer-0");
  }

  @Transactional
  public LoginResult login(LoginRequest request) {
    Member first = mapper.findByEmail(request.email());
    if (first == null || first.getStatus() == MemberStatus.WITHDRAWN) {
      passwordEncoder.matches(request.password(), timingEqualizerHash);
      return new LoginResult.BadCredentials();
    }
    if (isLocked(first)) {
      return new LoginResult.Locked();
    }
    boolean passwordMatches = passwordEncoder.matches(request.password(), first.getPassword());
    Member member = mapper.findByIdForUpdate(first.getId());
    if (member.getStatus() == MemberStatus.WITHDRAWN) {
      return new LoginResult.BadCredentials();
    }
    if (isLocked(member)) {
      return new LoginResult.Locked();
    }
    if (!passwordMatches) {
      recordFailure(member);
      return new LoginResult.BadCredentials();
    }
    mapper.updateLoginFailCount(member.getId(), 0);
    if (member.getStatus() == MemberStatus.SUSPENDED) {
      return new LoginResult.Suspended();
    }
    return new LoginResult.LoggedIn(memberService.toMemberMe(first));
  }

  private void recordFailure(Member member) {
    int failCount = member.getLoginFailCount() + 1;
    if (failCount >= properties.maxFailures()) {
      mapper.startLoginLock(member.getId(), now().plus(properties.duration()));
    } else {
      mapper.updateLoginFailCount(member.getId(), failCount);
    }
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }

  private boolean isLocked(Member member) {
    return member.getLoginLockedUntil() != null && member.getLoginLockedUntil().isAfter(now());
  }
}
