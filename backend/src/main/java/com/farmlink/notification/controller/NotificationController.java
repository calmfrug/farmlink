package com.farmlink.notification.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.notification.dto.NotificationItem;
import com.farmlink.notification.dto.UnreadCount;
import com.farmlink.notification.service.NotificationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NotificationController {

  private final NotificationService notificationService;

  public NotificationController(NotificationService notificationService) {
    this.notificationService = notificationService;
  }

  @GetMapping("/api/notifications")
  PageResponse<NotificationItem> list(
      @AuthenticationPrincipal LoginMember login, @Valid PageRequest page) {
    return notificationService.list(login.id(), page);
  }

  @GetMapping("/api/notifications/unread-count")
  UnreadCount unreadCount(@AuthenticationPrincipal LoginMember login) {
    return notificationService.countUnread(login.id());
  }

  @PostMapping("/api/notifications/{id:\\d+}/read")
  NotificationItem markRead(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return notificationService.markRead(id, login.id());
  }

  @PostMapping("/api/notifications/read-all")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void markAllRead(@AuthenticationPrincipal LoginMember login) {
    notificationService.markAllRead(login.id());
  }
}
