package com.farmlink.notification.service;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.dto.NotificationItem;
import com.farmlink.notification.dto.UnreadCount;
import com.farmlink.notification.mapper.NotificationMapper;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {

  private final NotificationMapper mapper;
  private final Clock clock;

  public NotificationService(NotificationMapper mapper, Clock clock) {
    this.mapper = mapper;
    this.clock = clock;
  }

  public void notify(
      Long memberId, NotificationType type, Long jobPostId, Long applicationId, String jobTitle) {}

  public void notifyAll(
      Collection<Long> memberIds, NotificationType type, Long jobPostId, String jobTitle) {}

  public PageResponse<NotificationItem> list(Long memberId, PageRequest page) {
    return PageResponse.of(List.of(), page, 0);
  }

  public UnreadCount unreadCount(Long memberId) {
    return new UnreadCount(0);
  }

  public NotificationItem markRead(Long notificationId, Long memberId) {
    return null;
  }

  public void markAllRead(Long memberId) {}
}
