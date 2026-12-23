package com.farmlink.notification;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("farmlink.push")
public record PushProperties(
    List<String> allowedHosts,
    String vapidPublicKey,
    int batchSendHour,
    String vapidPrivateKey,
    String vapidSubject,
    List<Integer> retryMinutes,
    int concurrency) {

  @Override
  public String toString() {
    return "PushProperties[]";
  }
}
