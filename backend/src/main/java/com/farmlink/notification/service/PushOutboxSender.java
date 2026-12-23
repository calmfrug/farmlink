package com.farmlink.notification.service;

import com.farmlink.notification.PushProperties;
import com.farmlink.notification.domain.NotificationOutboxSendRow;
import com.farmlink.notification.domain.PushMessage;
import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.domain.PushTarget;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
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
  private final AtomicInteger consecutiveFailures = new AtomicInteger();
  private volatile boolean stopping;
  private volatile boolean cycleHalted;
  private volatile LocalDateTime pausedUntil = LocalDateTime.MIN;

  public PushOutboxSender(
      NotificationOutboxMapper outboxMapper,
      PushSubscriptionService subscriptionService,
      PushChannel channel,
      PushProperties properties,
      Clock clock) {
    if (properties.concurrency() < 1) {
      throw new IllegalStateException("farmlink.push.concurrency는 1 이상이어야 합니다.");
    }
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
    LocalDateTime startedAt = now();
    if (startedAt.isBefore(pausedUntil)) {
      return;
    }
    cycleHalted = false;
    try (ExecutorService workers = Executors.newFixedThreadPool(properties.concurrency())) {
      dispatchDueRows(startedAt, workers);
    }
    if (consecutiveFailures.get() >= MAX_CONSECUTIVE_FAILURES) {
      consecutiveFailures.set(MAX_CONSECUTIVE_FAILURES - 1);
    }
  }

  private void dispatchDueRows(LocalDateTime startedAt, ExecutorService workers) {
    Semaphore slots = new Semaphore(properties.concurrency());
    long afterId = 0;
    while (acquire(slots, 1)) {
      slots.release();
      List<Long> ids = outboxMapper.findDuePendingIds(startedAt, afterId, BATCH_SIZE);
      for (Long id : ids) {
        int needed = isProbing() ? properties.concurrency() : 1;
        if (!acquire(slots, needed)) {
          return;
        }
        workers.execute(() -> {
          try {
            process(id, startedAt);
          } catch (RuntimeException e) {
            log.warn("outbox 행 처리 실패 id={} error={}", id, e.getClass().getSimpleName());
          } finally {
            slots.release(needed);
          }
        });
      }
      if (ids.size() < BATCH_SIZE) {
        return;
      }
      afterId = ids.get(ids.size() - 1);
    }
  }

  private boolean acquire(Semaphore slots, int needed) {
    try {
      slots.acquire(needed);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
    return !stopping && !cycleHalted;
  }

  private boolean isProbing() {
    return consecutiveFailures.get() >= MAX_CONSECUTIVE_FAILURES - 1;
  }

  private void process(Long id, LocalDateTime dueAt) {
    NotificationOutboxSendRow row = outboxMapper.findSendRow(id, dueAt);
    if (row == null || !"PENDING".equals(row.status())) {
      return;
    }
    if (row.attemptCount() >= maxAttempts()) {
      outboxMapper.markFailed(id, row.attemptCount(), UNKNOWN_RESULT);
      return;
    }
    if (row.message() == null || !"ACTIVE".equals(row.memberStatus())) {
      outboxMapper.markSkipped(id, row.attemptCount(), now());
      return;
    }
    if (!subscriptionService.isPushEnabled(row.memberId())) {
      outboxMapper.markSkipped(id, row.attemptCount(), now());
      return;
    }
    List<PushTarget> targets = subscriptionService.subscriptions(row.memberId());
    if (targets.isEmpty()) {
      outboxMapper.markSkipped(id, row.attemptCount(), now());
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
    LocalDateTime resumeAt = LocalDateTime.MIN;
    for (PushTarget target : targets) {
      PushResult result = send(target, message);
      if (Thread.currentThread().isInterrupted()) {
        cycleHalted = true;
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
        if (result.retryAfter() != null) {
          resumeAt = later(resumeAt, pauseFor(result.retryAfter()));
        }
      }
    }
    countResult(deliveredOrGone);
    LocalDateTime writtenAt = now();
    if (retry) {
      handleRetry(row, attempt, writtenAt, resumeAt, lastError);
      return;
    }
    if (sent) {
      outboxMapper.markSent(id, writtenAt);
    } else {
      outboxMapper.markSkipped(id, attempt, writtenAt);
    }
  }

  private void countResult(boolean deliveredOrGone) {
    if (deliveredOrGone) {
      consecutiveFailures.set(0);
      return;
    }
    int failures = consecutiveFailures.incrementAndGet();
    if (failures == MAX_CONSECUTIVE_FAILURES) {
      log.warn("일시 실패가 이어져 이번 주기 발송을 멈춥니다");
    }
    if (failures >= MAX_CONSECUTIVE_FAILURES) {
      cycleHalted = true;
    }
  }

  private synchronized LocalDateTime pauseFor(Duration retryAfter) {
    LocalDateTime resumeAt = now().plusSeconds(1).plus(retryAfter);
    pausedUntil = later(pausedUntil, resumeAt);
    cycleHalted = true;
    return resumeAt;
  }

  private PushResult send(PushTarget target, PushMessage message) {
    try {
      return channel.send(target, message);
    } catch (Exception e) {
      return PushResult.retry(e.getClass().getSimpleName());
    }
  }

  private void handleRetry(
      NotificationOutboxSendRow row,
      int attempt,
      LocalDateTime now,
      LocalDateTime resumeAt,
      String lastError) {
    String error = truncate(lastError);
    if (attempt >= maxAttempts()) {
      outboxMapper.markFailed(row.id(), attempt, error);
      return;
    }
    LocalDateTime nextAttemptAt = later(now.plusMinutes(retryMinutes(attempt)), resumeAt);
    outboxMapper.markRetry(row.id(), attempt, nextAttemptAt, error);
  }

  private int maxAttempts() {
    return properties.retryMinutes().size() + 1;
  }

  private int retryMinutes(int attempt) {
    List<Integer> retryMinutes = properties.retryMinutes();
    return retryMinutes.get(Math.min(attempt, retryMinutes.size()) - 1);
  }

  private static LocalDateTime later(LocalDateTime a, LocalDateTime b) {
    return a.isAfter(b) ? a : b;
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
