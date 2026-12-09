package com.farmlink.common.block;

public final class NoMemberBlockPolicy implements MemberBlockPolicy {

  @Override
  public boolean isBlocked(Long aId, Long bId) {
    return false;
  }
}
