package com.farmlink.member;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("farmlink.admin")
public record AdminProperties(
    String email, String password, boolean required, boolean forcePasswordChange) {

  @Override
  public String toString() {
    return "AdminProperties[required="
        + required
        + ", forcePasswordChange="
        + forcePasswordChange
        + "]";
  }
}
