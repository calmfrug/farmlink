package com.farmlink.notification.controller;

import com.farmlink.common.security.LoginMember;
import com.farmlink.notification.dto.NotificationSetting;
import com.farmlink.notification.dto.NotificationSettingUpdateRequest;
import com.farmlink.notification.dto.PushPublicKey;
import com.farmlink.notification.dto.PushSubscriptionRequest;
import com.farmlink.notification.dto.PushUnsubscribeRequest;
import com.farmlink.notification.service.PushSubscriptionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PushController {

  private final PushSubscriptionService pushSubscriptionService;

  public PushController(PushSubscriptionService pushSubscriptionService) {
    this.pushSubscriptionService = pushSubscriptionService;
  }

  @GetMapping("/api/push/public-key")
  PushPublicKey publicKey() {
    return new PushPublicKey(pushSubscriptionService.publicKey());
  }

  @PostMapping("/api/push/subscriptions")
  NotificationSetting subscribe(
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody PushSubscriptionRequest request) {
    return pushSubscriptionService.subscribe(login.id(), request);
  }

  @PostMapping("/api/push/subscriptions/unsubscribe")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void unsubscribe(
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody PushUnsubscribeRequest request) {
    pushSubscriptionService.unsubscribe(login.id(), request.endpoint());
  }

  @GetMapping("/api/members/me/notification-setting")
  NotificationSetting getSetting(@AuthenticationPrincipal LoginMember login) {
    return pushSubscriptionService.getSetting(login.id());
  }

  @PatchMapping("/api/members/me/notification-setting")
  NotificationSetting updateSetting(
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody NotificationSettingUpdateRequest request) {
    return pushSubscriptionService.updateSetting(login.id(), request.pushEnabled());
  }
}
