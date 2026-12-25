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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

  private static final int NOTIFY_EACH_BATCH_SIZE = 500;
  public static final int NOTIFICATION_RETENTION_DAYS = 90;
  public static final int OUTBOX_RETENTION_DAYS = 30;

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
    Set<String> seenKeys = new HashSet<>();
    for (int start = 0; start < drafts.size(); start += NOTIFY_EACH_BATCH_SIZE) {
      List<NotificationDraft> batch =
          drafts.subList(start, Math.min(start + NOTIFY_EACH_BATCH_SIZE, drafts.size()));
      List<NotificationDraft> kept = new ArrayList<>();
      for (NotificationDraft draft : batch) {
        String key = draft.dedupeKey();
        if (key == null || seenKeys.add(key)) {
          kept.add(draft);
        }
      }
      if (kept.isEmpty()) {
        continue;
      }
      List<NewNotification> notifications = toNotifications(type, kept, now);
      try {
        mapper.insert(notifications);
      } catch (DuplicateKeyException e) {
        List<String> keys =
            kept.stream()
                .map(NotificationDraft::dedupeKey)
                .filter(key -> key != null)
                .distinct()
                .toList();
        if (keys.isEmpty()) {
          throw e;
        }
        Set<String> existing = new HashSet<>(mapper.findExistingDedupeKeys(keys));
        List<NotificationDraft> remaining =
            kept.stream()
                .filter(draft -> draft.dedupeKey() == null || !existing.contains(draft.dedupeKey()))
                .toList();
        if (remaining.isEmpty()) {
          continue;
        }
        notifications = toNotifications(type, remaining, now);
        mapper.insert(notifications);
      }
      insertOutbox(type, notifications, now);
    }
  }

  private static List<NewNotification> toNotifications(
      NotificationType type, List<NotificationDraft> drafts, LocalDateTime now) {
    return drafts.stream()
        .map(draft ->
            NewNotification.of(
                draft.memberId(),
                type,
                type.message(draft.jobTitle(), draft.params()),
                draft.jobPostId(),
                draft.applicationId(),
                draft.dedupeKey(),
                now))
        .toList();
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
  public Set<String> existingDedupeKeys(List<String> keys) {
    return keys.isEmpty() ? Set.of() : Set.copyOf(mapper.findExistingDedupeKeys(keys));
  }

  @Transactional(readOnly = true)
  public PageResponse<NotificationItem> list(Long memberId, PageRequest page) {
    LocalDateTime visibleFrom = visibleFrom();
    List<NotificationItem> content =
        mapper.findByMember(memberId, visibleFrom, page.size(), page.offset()).stream()
            .map(NotificationService::toItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countByMember(memberId, visibleFrom));
  }

  @Transactional(readOnly = true)
  public UnreadCount countUnread(Long memberId) {
    return new UnreadCount(mapper.countUnread(memberId, visibleFrom()));
  }

  @Transactional
  public NotificationItem markRead(Long notificationId, Long memberId) {
    NotificationRow row = mapper.findById(notificationId);
    if (row == null || row.createdAt().isBefore(visibleFrom())) {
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
    List<Long> ids = mapper.findUnreadIds(memberId, visibleFrom());
    if (!ids.isEmpty()) {
      mapper.markReadByIds(ids, now());
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void deleteOf(Long memberId) {
    mapper.deleteOfMember(memberId);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int purgeExpired(LocalDate targetDate, int limit) {
    LocalDateTime notificationsKeptFrom = keptFrom(targetDate, NOTIFICATION_RETENTION_DAYS);
    List<Long> outboxIds =
        outboxMapper.findExpiredIds(
            keptFrom(targetDate, OUTBOX_RETENTION_DAYS), notificationsKeptFrom, limit);
    int deleted =
        outboxIds.isEmpty() ? 0 : outboxMapper.deleteExpiredByIds(outboxIds, notificationsKeptFrom);
    if (outboxIds.size() == limit) {
      return deleted;
    }
    List<Long> ids = mapper.findIdsCreatedBefore(notificationsKeptFrom, limit - outboxIds.size());
    return deleted + (ids.isEmpty() ? 0 : mapper.deleteByIds(ids));
  }

  private LocalDateTime visibleFrom() {
    return keptFrom(LocalDate.now(clock).minusDays(1), NOTIFICATION_RETENTION_DAYS);
  }

  private static LocalDateTime keptFrom(LocalDate targetDate, int retentionDays) {
    return targetDate.minusDays(retentionDays - 1L).atStartOfDay();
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
