package com.farmlink.member;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("farmlink.password-hash")
public record PasswordHashProperties(int maxConcurrent, int maxWaiting, Duration maxWait) {

  public PasswordHashProperties {
    if (maxConcurrent < 1 || maxWaiting < 0 || maxWait == null || maxWait.isNegative()) {
      throw new IllegalArgumentException(
          "farmlink.password-hash의 max-concurrent는 1 이상, max-waiting과 max-wait는 0 이상이어야 합니다.");
    }
  }
}
