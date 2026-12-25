package com.farmlink.common.security;

public interface MemberStatusReader {

  boolean isCurrent(Long memberId, int credentialVersion);
}
