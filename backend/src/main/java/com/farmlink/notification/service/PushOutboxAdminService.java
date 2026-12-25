package com.farmlink.notification.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.notification.domain.NotificationOutboxAdminRow;
import com.farmlink.notification.domain.OutboxStatus;
import com.farmlink.notification.dto.OutboxItem;
import com.farmlink.notification.dto.OutboxSummary;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PushOutboxAdminService {

  private static final int SUMMARY_DAYS = 7;

  private final NotificationOutboxMapper outboxMapper;
  private final Clock clock;

  public PushOutboxAdminService(NotificationOutboxMapper outboxMapper, Clock clock) {
    this.outboxMapper = outboxMapper;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public OutboxSummary summary() {
    return outboxMapper.summary(now().minusDays(SUMMARY_DAYS));
  }

  @Transactional(readOnly = true)
  public PageResponse<OutboxItem> list(OutboxStatus status, PageRequest page) {
    List<OutboxItem> content =
        outboxMapper.findAdminRows(status, page.size(), page.offset()).stream()
            .map(PushOutboxAdminService::toItem)
            .toList();
    return PageResponse.of(content, page, () -> outboxMapper.countAdminRows(status));
  }

  @Transactional
  public OutboxItem retry(Long id) {
    LocalDateTime now = now();
    if (outboxMapper.retryFailed(id, now) == 0) {
      if (outboxMapper.findAdminRowById(id) == null) {
        throw new BusinessException(ErrorCode.NOT_FOUND);
      }
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    return toItem(outboxMapper.findAdminRowById(id));
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }

  private static OutboxItem toItem(NotificationOutboxAdminRow row) {
    return new OutboxItem(
        row.id(),
        row.notificationId(),
        row.memberId(),
        row.type(),
        row.message(),
        row.status(),
        row.attemptCount(),
        offset(row.sendAfter()),
        offset(row.nextAttemptAt()),
        row.lastError(),
        offset(row.sentAt()),
        offset(row.createdAt()));
  }

  private static OffsetDateTime offset(LocalDateTime value) {
    return value == null ? null : value.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
