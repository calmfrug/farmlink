package com.farmlink.notification.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.notification.PushProperties;
import com.farmlink.notification.domain.NewNotification;
import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationOutboxRow;
import com.farmlink.notification.domain.NotificationRow;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.dto.NotificationItem;
import com.farmlink.notification.dto.UnreadCount;
import com.farmlink.notification.mapper.NotificationMapper;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

  private static final int NOTIFY_EACH_BATCH_SIZE = 500;

  private final NotificationMapper mapper;
  private final NotificationOutboxMapper outboxMapper;
  private final PushProperties pushProperties;
  private final Clock clock;

  public NotificationService(
      NotificationMapper mapper,
      NotificationOutboxMapper outboxMapper,
      PushProperties pushProperties,
      Clock clock) {
    this.mapper = mapper;
    this.outboxMapper = outboxMapper;
    this.pushProperties = pushProperties;
    this.clock = clock;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void notify(
      Long memberId, NotificationType type, Long jobPostId, Long applicationId, String jobTitle) {
    save(List.of(memberId), type, type.message(jobTitle), jobPostId, applicationId);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void notify(
      Long memberId,
      NotificationType type,
      Long jobPostId,
      Long applicationId,
      String jobTitle,
      Map<String, String> params) {
    save(List.of(memberId), type, type.message(jobTitle, params), jobPostId, applicationId);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void notifyAll(
      Collection<Long> memberIds, NotificationType type, Long jobPostId, String jobTitle) {
    if (memberIds.isEmpty()) {
      return;
    }
    save(memberIds, type, type.message(jobTitle), jobPostId, null);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void notifyEach(NotificationType type, List<NotificationDraft> drafts) {
    if (drafts.isEmpty()) {
      return;
    }
    LocalDateTime now = now();
    for (int start = 0; start < drafts.size(); start += NOTIFY_EACH_BATCH_SIZE) {
      List<NotificationDraft> batch =
          drafts.subList(start, Math.min(start + NOTIFY_EACH_BATCH_SIZE, drafts.size()));
      List<NewNotification> notifications =
          batch.stream()
              .map(draft ->
                  NewNotification.of(
                      draft.memberId(),
                      type,
                      type.message(draft.jobTitle()),
                      draft.jobPostId(),
                      draft.applicationId(),
                      draft.dedupeKey(),
                      now))
              .toList();
      mapper.insert(notifications);
      insertOutbox(type, notifications, now);
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public boolean notifyOnce(
      Long memberId,
      NotificationType type,
      Long jobPostId,
      Long applicationId,
      String jobTitle,
      Map<String, String> params,
      String dedupeKey) {
    LocalDateTime now = now();
    NewNotification notification =
        NewNotification.of(
            memberId,
            type,
            type.message(jobTitle, params),
            jobPostId,
            applicationId,
            dedupeKey,
            now);
    try {
      mapper.insert(List.of(notification));
    } catch (DuplicateKeyException e) {
      return false;
    }
    insertOutbox(type, List.of(notification), now);
    return true;
  }

  private void save(
      Collection<Long> memberIds,
      NotificationType type,
      String message,
      Long jobPostId,
      Long applicationId) {
    LocalDateTime now = now();
    List<NewNotification> notifications =
        memberIds.stream()
            .map(id -> NewNotification.of(id, type, message, jobPostId, applicationId, now))
            .toList();
    mapper.insert(notifications);
    insertOutbox(type, notifications, now);
  }

  private void insertOutbox(
      NotificationType type, List<NewNotification> notifications, LocalDateTime now) {
    if (!type.external()) {
      return;
    }
    LocalDateTime sendAfter = sendAfter(type, now);
    outboxMapper.insertAll(
        notifications.stream()
            .map(row ->
                new NotificationOutboxRow(
                    row.getId(), row.getMemberId(), row.getType(), sendAfter, now))
            .toList());
  }

  private LocalDateTime sendAfter(NotificationType type, LocalDateTime now) {
    if (!type.batchCreated()) {
      return now;
    }
    LocalDateTime batchSendAt = now.toLocalDate().atTime(pushProperties.batchSendHour(), 0);
    return now.isBefore(batchSendAt) ? batchSendAt : now;
  }

  @Transactional(readOnly = true)
  public PageResponse<NotificationItem> list(Long memberId, PageRequest page) {
    List<NotificationItem> content =
        mapper.findByMember(memberId, page.size(), page.offset()).stream()
            .map(NotificationService::toItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countByMember(memberId));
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

  @Transactional(propagation = Propagation.MANDATORY)
  public void deleteOf(Long memberId) {
    mapper.deleteOfMember(memberId);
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
