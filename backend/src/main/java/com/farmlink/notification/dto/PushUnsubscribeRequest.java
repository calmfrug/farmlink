package com.farmlink.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PushUnsubscribeRequest(
    @NotBlank(message = NotificationInputRules.REQUIRED)
        @Size(max = 500, message = NotificationInputRules.ENDPOINT_MESSAGE)
        String endpoint) {

  @Override
  public String toString() {
    return "PushUnsubscribeRequest[]";
  }
}
