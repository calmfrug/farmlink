package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.LoginLockProperties;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoginAttemptRecorder {

  private final MemberMapper mapper;
  private final LoginLockProperties properties;
  private final Clock clock;

  public LoginAttemptRecorder(MemberMapper mapper, LoginLockProperties properties, Clock clock) {
    this.mapper = mapper;
    this.properties = properties;
    this.clock = clock;
  }

  @Transactional(noRollbackFor = BusinessException.class)
  public void record(Long memberId, boolean passwordMatches) {
    Member member = mapper.findByIdForUpdate(memberId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (member.getStatus() == MemberStatus.WITHDRAWN) {
      throw AuthService.badCredentials();
    }
    if (member.getLoginLockedUntil() != null && member.getLoginLockedUntil().isAfter(now)) {
      throw new BusinessException(ErrorCode.LOGIN_LOCKED);
    }
    if (!passwordMatches) {
      int failCount = member.getLoginFailCount() + 1;
      if (failCount >= properties.maxFailures()) {
        mapper.startLoginLock(memberId, now.plus(properties.duration()));
      } else {
        mapper.updateLoginFailCount(memberId, failCount);
      }
      throw AuthService.badCredentials();
    }
    mapper.updateLoginFailCount(memberId, 0);
    if (member.getStatus() == MemberStatus.SUSPENDED) {
      throw new BusinessException(ErrorCode.ACCOUNT_SUSPENDED);
    }
  }
}
