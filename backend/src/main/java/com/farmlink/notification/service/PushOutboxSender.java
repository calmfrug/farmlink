package com.farmlink.notification.service;

import com.farmlink.notification.PushProperties;
import com.farmlink.notification.domain.DueOutboxRow;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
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
  private static final int MAX_DELAY_HOURS = 24;
  private static final String TITLE = "farmlink";
  private static final String URL = "/my/notifications";
  private static final String UNKNOWN_RESULT = "결과 미확인";
  private static final String DEFERRED_TOO_LONG = MAX_DELAY_HOURS + "시간 넘게 미뤄짐";
  private static final String EXPIRED = MAX_DELAY_HOURS + "시간이 지나 보내지 않음";

  private final NotificationOutboxMapper outboxMapper;
  private final PushSubscriptionService subscriptionService;
  private final PushChannel channel;
  private final PushProperties properties;
  private final Clock clock;
  private final AtomicInteger consecutiveFailures = new AtomicInteger();
  private final Map<String, LocalDateTime> pausedUntil = new ConcurrentHashMap<>();
  private volatile boolean stopping;
  private volatile boolean cycleInterrupted;
  private volatile boolean retriesHalted;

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
    cycleInterrupted = false;
    retriesHalted = false;
    try (ExecutorService workers = Executors.newFixedThreadPool(properties.concurrency())) {
      Semaphore slots = new Semaphore(properties.concurrency());
      dispatchDueRows(startedAt, workers, slots, false);
      if (acquire(slots, properties.concurrency(), false)) {
        slots.release(properties.concurrency());
        retriesHalted = consecutiveFailures.get() >= MAX_CONSECUTIVE_FAILURES;
        dispatchDueRows(startedAt, workers, slots, true);
      }
    }
    if (consecutiveFailures.get() >= MAX_CONSECUTIVE_FAILURES) {
      consecutiveFailures.set(MAX_CONSECUTIVE_FAILURES - 1);
    }
  }

  private void dispatchDueRows(
      LocalDateTime startedAt, ExecutorService workers, Semaphore slots, boolean retries) {
    DueOutboxRow after = null;
    while (acquire(slots, 1, retries)) {
      slots.release();
      List<DueOutboxRow> rows = outboxMapper.findDuePending(startedAt, after, BATCH_SIZE, retries);
      for (DueOutboxRow row : rows) {
        int needed = retries && isProbing() ? properties.concurrency() : 1;
        if (!acquire(slots, needed, retries)) {
          return;
        }
        workers.execute(() -> {
          try {
            process(row.id(), startedAt);
          } catch (RuntimeException e) {
            log.warn("outbox 행 처리 실패 id={} error={}", row.id(), e.getClass().getSimpleName());
          } finally {
            slots.release(needed);
          }
        });
      }
      if (rows.size() < BATCH_SIZE) {
        return;
      }
      after = rows.getLast();
    }
  }

  private boolean acquire(Semaphore slots, int needed, boolean retries) {
    try {
      slots.acquire(needed);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      cycleInterrupted = true;
      return false;
    }
    if (stopping || cycleInterrupted || (retries && retriesHalted)) {
      slots.release(needed);
      return false;
    }
    return true;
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
    LocalDateTime sendBy = row.sendAfter().plusHours(MAX_DELAY_HOURS);
    if (now().isAfter(sendBy)) {
      outboxMapper.markFailed(id, row.attemptCount(), EXPIRED);
      return;
    }
    LocalDateTime pausedAt = pausedUntil(targets);
    if (pausedAt.isAfter(now())) {
      if (pausedAt.isAfter(sendBy)) {
        outboxMapper.markFailed(id, row.attemptCount(), DEFERRED_TOO_LONG);
      } else {
        outboxMapper.defer(id, row.attemptCount(), pausedAt);
      }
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
    boolean answered = false;
    String rejectedError = null;
    String lastError = null;
    LocalDateTime resumeAt = LocalDateTime.MIN;
    for (PushTarget target : targets) {
      PushResult result = send(target, message);
      if (Thread.currentThread().isInterrupted()) {
        cycleInterrupted = true;
        return;
      }
      switch (result.outcome()) {
        case SENT -> {
          sent = true;
          answered = true;
        }
        case GONE -> {
          subscriptionService.unsubscribe(row.memberId(), target.endpoint());
          answered = true;
        }
        case REJECTED -> {
          rejectedError = result.error();
          answered = true;
        }
        case RETRY -> {
          retry = true;
          lastError = result.error();
          if (result.retryAfter() != null) {
            resumeAt = later(resumeAt, pause(target.host(), result.retryAfter()));
          }
        }
      }
    }
    countResult(answered);
    LocalDateTime writtenAt = now();
    if (retry) {
      handleRetry(row, attempt, writtenAt, resumeAt, lastError);
      return;
    }
    if (sent) {
      outboxMapper.markSent(id, writtenAt);
    } else if (rejectedError != null) {
      outboxMapper.markFailed(id, attempt, truncate(rejectedError));
    } else {
      outboxMapper.markSkipped(id, attempt, writtenAt);
    }
  }

  private void countResult(boolean answered) {
    if (answered) {
      consecutiveFailures.set(0);
      return;
    }
    int failures = consecutiveFailures.incrementAndGet();
    if (failures == MAX_CONSECUTIVE_FAILURES) {
      log.warn("일시 실패가 이어져 이번 주기의 재시도 발송을 멈춥니다");
    }
    if (failures >= MAX_CONSECUTIVE_FAILURES) {
      retriesHalted = true;
    }
  }

  private LocalDateTime pause(String host, Duration retryAfter) {
    LocalDateTime resumeAt = now().plusSeconds(1).plus(retryAfter);
    return pausedUntil.merge(host, resumeAt, PushOutboxSender::later);
  }

  private LocalDateTime pausedUntil(List<PushTarget> targets) {
    LocalDateTime latest = LocalDateTime.MIN;
    for (PushTarget target : targets) {
      latest = later(latest, pausedUntil.getOrDefault(target.host(), LocalDateTime.MIN));
    }
    return latest;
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
