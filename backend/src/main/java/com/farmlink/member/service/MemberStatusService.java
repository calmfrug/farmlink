package com.farmlink.member.service;

import com.farmlink.common.security.MemberStatusReader;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.mapper.MemberMapper;
import org.springframework.stereotype.Service;

/** MemberStatusFilter가 요청마다 부르는 회원 상태 읽기. 잠금 없는 PK 조회다. */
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
