package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoginAttemptService {

  private final MemberMapper mapper;
  private final MemberService memberService;
  private final Clock clock;

  public LoginAttemptService(MemberMapper mapper, MemberService memberService, Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.clock = clock;
  }

  @Transactional
  public LoginResult settle(Member checked, boolean passwordMatches) {
    Member member = mapper.findByIdForUpdate(checked.getId());
    if (member.getStatus() == MemberStatus.WITHDRAWN) {
      return new LoginResult.BadCredentials();
    }
    if (!member.getPassword().equals(checked.getPassword())) {
      throw new BusinessException(ErrorCode.CONFLICT_RETRY);
    }
    if (!passwordMatches) {
      return new LoginResult.BadCredentials();
    }
    if (member.getStatus() == MemberStatus.SUSPENDED) {
      return new LoginResult.Suspended();
    }
    LocalDateTime expiresAt = member.getTemporaryPasswordExpiresAt();
    if (expiresAt != null && !LocalDateTime.now(clock).isBefore(expiresAt)) {
      return new LoginResult.PasswordExpired();
    }
    return new LoginResult.LoggedIn(
        memberService.toMemberMe(mapper.findById(member.getId())), member.getCredentialVersion());
  }
}
