package com.farmlink.member;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("farmlink.signup")
public record SignupLimitProperties(int dailyPerIp) {

  public SignupLimitProperties {
    if (dailyPerIp < 1) {
      throw new IllegalArgumentException("farmlink.signup.daily-per-ip는 1 이상이어야 합니다.");
    }
  }
}
