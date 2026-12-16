package com.farmlink.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PushSubscriptionRequest(
    @NotBlank(message = NotificationInputRules.REQUIRED)
        @Size(max = 500, message = NotificationInputRules.ENDPOINT_MESSAGE)
        String endpoint,
    @NotBlank(message = NotificationInputRules.REQUIRED)
        @Size(max = 100, message = NotificationInputRules.KEY_MESSAGE)
        @Pattern(
            regexp = NotificationInputRules.KEY_REGEX,
            message = NotificationInputRules.KEY_MESSAGE)
        String p256dh,
    @NotBlank(message = NotificationInputRules.REQUIRED)
        @Size(max = 50, message = NotificationInputRules.KEY_MESSAGE)
        @Pattern(
            regexp = NotificationInputRules.KEY_REGEX,
            message = NotificationInputRules.KEY_MESSAGE)
        String auth) {

  @Override
  public String toString() {
    return "PushSubscriptionRequest[]";
  }
}
