package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.LoginLockProperties;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoginAttemptService {

  private final MemberMapper mapper;
  private final MemberService memberService;
  private final LoginLockProperties properties;
  private final Clock clock;

  public LoginAttemptService(
      MemberMapper mapper,
      MemberService memberService,
      LoginLockProperties properties,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.properties = properties;
    this.clock = clock;
  }

  @Transactional
  public LoginResult settle(Member checked, boolean passwordMatches) {
    Member member = mapper.findByIdForUpdate(checked.getId());
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (member.getStatus() == MemberStatus.WITHDRAWN) {
      return new LoginResult.BadCredentials();
    }
    if (member.isLoginLocked(now)) {
      return new LoginResult.Locked();
    }
    if (!member.getPassword().equals(checked.getPassword())) {
      throw new BusinessException(ErrorCode.CONFLICT_RETRY);
    }
    if (!passwordMatches) {
      recordFailure(member, now);
      return new LoginResult.BadCredentials();
    }
    if (member.getLoginFailCount() != 0) {
      mapper.updateLoginFailCount(member.getId(), 0);
    }
    if (member.getStatus() == MemberStatus.SUSPENDED) {
      return new LoginResult.Suspended();
    }
    return new LoginResult.LoggedIn(
        memberService.toMemberMe(mapper.findById(member.getId())), member.getCredentialVersion());
  }

  private void recordFailure(Member member, LocalDateTime now) {
    int failCount = member.getLoginFailCount() + 1;
    if (failCount >= properties.maxFailures()) {
      mapper.startLoginLock(member.getId(), now.plus(properties.duration()));
    } else {
      mapper.updateLoginFailCount(member.getId(), failCount);
    }
  }
}
