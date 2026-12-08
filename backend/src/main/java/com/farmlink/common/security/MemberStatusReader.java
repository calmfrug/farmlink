package com.farmlink.common.security;

public interface MemberStatusReader {

  /** 잠금 없는 PK 읽기. 회원이 없거나 status가 ACTIVE가 아니면 false다. */
  boolean isActive(Long memberId);
}
