package com.farmlink.common.block;

public interface MemberBlockPolicy {

  boolean isBlocked(Long aId, Long bId);
}
