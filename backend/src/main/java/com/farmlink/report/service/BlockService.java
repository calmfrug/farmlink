package com.farmlink.report.service;

import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.service.MemberService;
import com.farmlink.report.dto.BlockItem;
import com.farmlink.report.dto.BlockSearchRequest;
import com.farmlink.report.mapper.BlockMapper;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BlockService implements MemberBlockPolicy {

  private final BlockMapper mapper;
  private final MemberService memberService;
  private final Clock clock;

  public BlockService(BlockMapper mapper, MemberService memberService, Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.clock = clock;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean isBlocked(Long aId, Long bId) {
    return mapper.existsActiveForShare(Math.min(aId, bId), Math.max(aId, bId));
  }

  @Transactional(readOnly = true)
  public PageResponse<BlockItem> search(BlockSearchRequest request, PageRequest page) {
    return PageResponse.of(List.of(), page, 0);
  }

  @Transactional
  public BlockItem release(Long blockId, ReasonRequest request, Long adminId) {
    return null;
  }
}
