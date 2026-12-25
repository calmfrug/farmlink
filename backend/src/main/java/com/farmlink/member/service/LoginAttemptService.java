package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.mapper.MemberMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoginAttemptService {

  private final MemberMapper mapper;
  private final MemberService memberService;

  public LoginAttemptService(MemberMapper mapper, MemberService memberService) {
    this.mapper = mapper;
    this.memberService = memberService;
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
    return new LoginResult.LoggedIn(
        memberService.toMemberMe(mapper.findById(member.getId())), member.getCredentialVersion());
  }
}
