package com.farmlink.common.block;

public interface MemberBlockPolicy {

  /** 호출자가 두 member를 잠근 뒤 부른다. */
  boolean isBlocked(Long aId, Long bId);
}
