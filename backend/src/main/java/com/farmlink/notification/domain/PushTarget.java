package com.farmlink.notification.domain;

public record PushTarget(String endpoint, String p256dh, String auth) {

  @Override
  public String toString() {
    return "PushTarget[]";
  }
}
