package com.farmlink.notification.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.notification.domain.NotificationRow;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.dto.NotificationItem;
import com.farmlink.notification.dto.UnreadCount;
import com.farmlink.notification.mapper.NotificationMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

  private final NotificationMapper mapper;
  private final Clock clock;

  public NotificationService(NotificationMapper mapper, Clock clock) {
    this.mapper = mapper;
    this.clock = clock;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void notify(
      Long memberId, NotificationType type, Long jobPostId, Long applicationId, String jobTitle) {
    mapper.insert(List.of(memberId), type, type.message(jobTitle), jobPostId, applicationId, now());
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void notify(
      Long memberId,
      NotificationType type,
      Long jobPostId,
      Long applicationId,
      String jobTitle,
      Map<String, String> params) {
    mapper.insert(
        List.of(memberId), type, type.message(jobTitle, params), jobPostId, applicationId, now());
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void notifyAll(
      Collection<Long> memberIds, NotificationType type, Long jobPostId, String jobTitle) {
    if (memberIds.isEmpty()) {
      return;
    }
    mapper.insert(memberIds, type, type.message(jobTitle), jobPostId, null, now());
  }

  @Transactional(readOnly = true)
  public PageResponse<NotificationItem> list(Long memberId, PageRequest page) {
    List<NotificationItem> content =
        mapper.findByMember(memberId, page.size(), page.offset()).stream()
            .map(NotificationService::toItem)
            .toList();
    return PageResponse.of(content, page, mapper.countByMember(memberId));
  }

  @Transactional(readOnly = true)
  public UnreadCount countUnread(Long memberId) {
    return new UnreadCount(mapper.countUnread(memberId));
  }

  @Transactional
  public NotificationItem markRead(Long notificationId, Long memberId) {
    NotificationRow row = mapper.findById(notificationId);
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!row.memberId().equals(memberId)) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    if (row.readAt() == null) {
      mapper.markRead(notificationId, now());
      row = mapper.findById(notificationId);
    }
    return toItem(row);
  }

  @Transactional
  public void markAllRead(Long memberId) {
    mapper.markAllRead(memberId, now());
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }

  private static NotificationItem toItem(NotificationRow row) {
    return new NotificationItem(
        row.id(),
        row.type(),
        row.message(),
        row.jobPostId(),
        row.applicationId(),
        row.readAt() != null,
        row.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime());
  }
}
