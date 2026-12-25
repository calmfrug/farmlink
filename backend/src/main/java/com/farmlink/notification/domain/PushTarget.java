package com.farmlink.notification.domain;

import java.net.URI;
import java.util.Locale;

public record PushTarget(String endpoint, String p256dh, String auth) {

  public String host() {
    try {
      String host = URI.create(endpoint).getHost();
      return host == null ? "" : host.toLowerCase(Locale.ROOT);
    } catch (IllegalArgumentException e) {
      return "";
    }
  }

  @Override
  public String toString() {
    return "PushTarget[]";
  }
}
