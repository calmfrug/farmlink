package com.farmlink.job.dto;

public record Viewer(Long memberId, boolean admin) {

  public static Viewer anonymous() {
    return new Viewer(null, false);
  }

  public boolean isAnonymous() {
    return memberId == null && !admin;
  }

  public boolean isMember(Long id) {
    return memberId != null && memberId.equals(id);
  }
}
