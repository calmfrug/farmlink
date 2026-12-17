package com.farmlink.member.domain;

public record StoredHistoryChanges(Long id, String changes) {

  @Override
  public String toString() {
    return "StoredHistoryChanges[id=" + id + "]";
  }
}
