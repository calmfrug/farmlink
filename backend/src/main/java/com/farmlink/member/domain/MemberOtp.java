package com.farmlink.member.domain;

public record MemberOtp(Long id, String email, byte[] secret, byte[] pendingSecret, Long lastStep) {

  @Override
  public String toString() {
    return "MemberOtp[id=" + id + ", lastStep=" + lastStep + "]";
  }
}
