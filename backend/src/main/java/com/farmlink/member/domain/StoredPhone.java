package com.farmlink.member.domain;

public record StoredPhone(Long id, String phone) {

  @Override
  public String toString() {
    return "StoredPhone[id=" + id + "]";
  }
}
