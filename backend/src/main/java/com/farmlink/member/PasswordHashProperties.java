package com.farmlink.member;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("farmlink.password-hash")
public record PasswordHashProperties(int maxConcurrent, Seats seats, Duration maxWait) {

  public record Seats(int login, int signup, int signedIn) {}

  public PasswordHashProperties {
    if (maxConcurrent < 1
        || seats == null
        || seats.login() < 1
        || seats.signup() < 1
        || seats.signedIn() < 1
        || maxWait == null
        || maxWait.isNegative()) {
      throw new IllegalArgumentException(
          "farmlink.password-hash의 max-concurrent와 seats의 login, signup, signed-in은 1 이상,"
              + " max-wait는 0 이상이어야 합니다.");
    }
  }
}
