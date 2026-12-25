package com.farmlink.common.security;

public interface MemberStatusReader {

  /** 잠금 없는 PK 읽기. 회원이 ACTIVE이고 credential_version이 같을 때만 true다. */
  boolean isCurrent(Long memberId, int credentialVersion);
}
