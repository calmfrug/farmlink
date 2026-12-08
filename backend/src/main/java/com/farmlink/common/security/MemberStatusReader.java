package com.farmlink.common.security;

/** 회원 상태 확인 확장점(ADR-021). member가 구현하고 MemberStatusFilter가 호출한다. */
public interface MemberStatusReader {

  /** 잠금 없는 PK 읽기. 회원이 없거나 status가 ACTIVE가 아니면 false다. */
  boolean isActive(Long memberId);
}
