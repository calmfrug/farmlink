package com.farmlink.report.service;

import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.report.mapper.BlockMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BlockService implements MemberBlockPolicy {

  private final BlockMapper mapper;

  public BlockService(BlockMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean isBlocked(Long aId, Long bId) {
    return mapper.existsActiveForShare(Math.min(aId, bId), Math.max(aId, bId));
  }
}
