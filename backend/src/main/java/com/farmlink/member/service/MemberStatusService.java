package com.farmlink.member.service;

import com.farmlink.common.security.MemberStatusReader;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.mapper.MemberMapper;
import org.springframework.stereotype.Service;

@Service
public class MemberStatusService implements MemberStatusReader {

  private final MemberMapper mapper;

  public MemberStatusService(MemberMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public boolean isActive(Long memberId) {
    return mapper.findStatusById(memberId) == MemberStatus.ACTIVE;
  }
}
