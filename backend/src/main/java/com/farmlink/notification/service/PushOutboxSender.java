package com.farmlink.notification.service;

import com.farmlink.notification.PushProperties;
import com.farmlink.notification.domain.NotificationOutboxSendRow;
import com.farmlink.notification.domain.PushMessage;
import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.domain.PushTarget;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

public class PushOutboxSender {

  private static final Logger log = LoggerFactory.getLogger(PushOutboxSender.class);
  private static final int BATCH_SIZE = 50;
  private static final int MAX_CONSECUTIVE_FAILURES = 5;
  private static final int MAX_ERROR_LENGTH = 100;
  private static final String TITLE = "farmlink";
  private static final String URL = "/my/notifications";
  private static final String UNKNOWN_RESULT = "결과 미확인";

  private final NotificationOutboxMapper outboxMapper;
  private final PushSubscriptionService subscriptionService;
  private final PushChannel channel;
  private final PushProperties properties;
  private final Clock clock;
  private volatile boolean stopping;
  private int consecutiveFailures;

  public PushOutboxSender(
      NotificationOutboxMapper outboxMapper,
      PushSubscriptionService subscriptionService,
      PushChannel channel,
      PushProperties properties,
      Clock clock) {
    this.outboxMapper = outboxMapper;
    this.subscriptionService = subscriptionService;
    this.channel = channel;
    this.properties = properties;
    this.clock = clock;
  }

  @EventListener(ContextClosedEvent.class)
  public void stop() {
    stopping = true;
  }

  @Scheduled(
      fixedDelayString = "${farmlink.push.poll-ms}",
      initialDelayString = "${farmlink.push.poll-ms}")
  public void sendPending() {
    LocalDateTime now = now();
    long afterId = 0;
    while (!shouldStop()) {
      List<Long> ids = outboxMapper.findDuePendingIds(now, afterId, BATCH_SIZE);
      for (Long id : ids) {
        if (shouldStop()) {
          return;
        }
        try {
          process(id);
        } catch (RuntimeException e) {
          log.warn("outbox 행 처리 실패 id={} error={}", id, e.getClass().getSimpleName());
        }
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
          log.warn("일시 실패가 이어져 이번 주기 발송을 멈춥니다");
          consecutiveFailures = MAX_CONSECUTIVE_FAILURES - 1;
          return;
        }
      }
      if (ids.size() < BATCH_SIZE) {
        return;
      }
      afterId = ids.get(ids.size() - 1);
    }
  }

  private boolean shouldStop() {
    return stopping || Thread.currentThread().isInterrupted();
  }

  private void process(Long id) {
    NotificationOutboxSendRow row = outboxMapper.findSendRow(id);
    if (row == null || !"PENDING".equals(row.status())) {
      return;
    }
    if (row.attemptCount() >= maxAttempts()) {
      outboxMapper.markFailed(id, UNKNOWN_RESULT);
      return;
    }
    if (row.message() == null || !"ACTIVE".equals(row.memberStatus())) {
      outboxMapper.markSkipped(id, now());
      return;
    }
    if (!subscriptionService.isPushEnabled(row.memberId())) {
      outboxMapper.markSkipped(id, now());
      return;
    }
    List<PushTarget> targets = subscriptionService.subscriptions(row.memberId());
    if (targets.isEmpty()) {
      outboxMapper.markSkipped(id, now());
      return;
    }
    int attempt = row.attemptCount() + 1;
    LocalDateTime nextAttemptAt = now().plusMinutes(retryMinutes(attempt));
    if (outboxMapper.recordAttempt(id, attempt, nextAttemptAt) != 1) {
      return;
    }
    PushMessage message =
        new PushMessage(TITLE, row.message(), "notification-" + row.notificationId(), URL);
    boolean sent = false;
    boolean retry = false;
    boolean deliveredOrGone = false;
    String lastError = null;
    for (PushTarget target : targets) {
      PushResult result = send(target, message);
      if (Thread.currentThread().isInterrupted()) {
        return;
      }
      if (result.outcome() == PushResult.Outcome.SENT) {
        sent = true;
        deliveredOrGone = true;
      } else if (result.outcome() == PushResult.Outcome.GONE) {
        subscriptionService.unsubscribe(row.memberId(), target.endpoint());
        deliveredOrGone = true;
      } else {
        retry = true;
        lastError = result.error();
      }
    }
    consecutiveFailures = deliveredOrGone ? 0 : consecutiveFailures + 1;
    LocalDateTime writtenAt = now();
    if (retry) {
      handleRetry(row, attempt, writtenAt, lastError);
      return;
    }
    if (sent) {
      outboxMapper.markSent(id, writtenAt);
    } else {
      outboxMapper.markSkipped(id, writtenAt);
    }
  }

  private PushResult send(PushTarget target, PushMessage message) {
    try {
      return channel.send(target, message);
    } catch (Exception e) {
      return PushResult.retry(e.getClass().getSimpleName());
    }
  }

  private void handleRetry(
      NotificationOutboxSendRow row, int attempt, LocalDateTime now, String lastError) {
    String error = truncate(lastError);
    if (attempt >= maxAttempts()) {
      outboxMapper.markFailed(row.id(), error);
      return;
    }
    LocalDateTime nextAttemptAt = now.plusMinutes(retryMinutes(attempt));
    outboxMapper.markRetry(row.id(), nextAttemptAt, error);
  }

  private int maxAttempts() {
    return properties.retryMinutes().size() + 1;
  }

  private int retryMinutes(int attempt) {
    List<Integer> retryMinutes = properties.retryMinutes();
    return retryMinutes.get(Math.min(attempt, retryMinutes.size()) - 1);
  }

  private static String truncate(String value) {
    if (value == null || value.length() <= MAX_ERROR_LENGTH) {
      return value;
    }
    return value.substring(0, MAX_ERROR_LENGTH);
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }
}
