package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.notification.domain.DueOutboxRow;
import com.farmlink.notification.domain.NotificationOutboxSendRow;
import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.domain.PushTarget;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.notification.service.PushChannel;
import com.farmlink.notification.service.PushOutboxSender;
import com.farmlink.notification.service.PushSubscriptionService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.autoconfigure.context.LifecycleAutoConfiguration;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.scheduling.annotation.EnableScheduling;

class PushOutboxSenderShutdownTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final PushProperties PROPERTIES =
      new PushProperties(List.of("fcm.googleapis.com"), "", 9, "", "", List.of(1, 5, 30, 120), 1);
  private static final PushTarget TARGET =
      new PushTarget("https://fcm.googleapis.com/fcm/send/test", "p", "a");

  @Test
  @Timeout(10)
  @DisplayName("[NOT-04] 발송 중 컨텍스트가 닫히면 보내던 행의 결과까지 쓰고 다음 행은 보내지 않는다")
  void stopsAfterCurrentRowWhenContextClosedDuringSend() throws InterruptedException {
    NotificationOutboxMapper mapper = mock(NotificationOutboxMapper.class);
    PushSubscriptionService subscriptionService = mock(PushSubscriptionService.class);
    List<DueOutboxRow> batch = dueRows(50);
    when(mapper.findDuePending(any(), any(), anyInt(), anyBoolean())).thenReturn(batch);
    stubRow(mapper, subscriptionService, List.of(TARGET));
    CountDownLatch firstSendStarted = new CountDownLatch(1);
    CountDownLatch resumeSend = new CountDownLatch(1);
    AtomicInteger channelCalls = new AtomicInteger();
    AtomicInteger interrupts = new AtomicInteger();
    PushChannel channel =
        (target, message) -> {
          channelCalls.incrementAndGet();
          firstSendStarted.countDown();
          try {
            if (!resumeSend.await(5, TimeUnit.SECONDS)) {
              throw new IllegalStateException("컨텍스트 닫힘 신호를 기다리지 못했다");
            }
          } catch (InterruptedException e) {
            interrupts.incrementAndGet();
            Thread.currentThread().interrupt();
            return PushResult.retry("interrupted");
          }
          if (Thread.currentThread().isInterrupted()) {
            interrupts.incrementAndGet();
          }
          return PushResult.sent();
        };
    AnnotationConfigApplicationContext context =
        startContext(mapper, subscriptionService, channel, resumeSend);

    try {
      assertThat(firstSendStarted.await(5, TimeUnit.SECONDS)).isTrue();
      context.close();

      assertThat(channelCalls).hasValue(1);
      verify(mapper).markSent(any(), any());
      verify(mapper, never()).markRetry(anyLong(), anyInt(), any(), any());
      assertThat(interrupts).hasValue(0);
    } finally {
      context.close();
    }
  }

  @Test
  @Timeout(10)
  @DisplayName("[NOT-04] 구독이 두 개인 행을 보내는 중에 닫히면 두 구독 모두 보내고 결과를 쓴다")
  void finishesAllSubscriptionsOfCurrentRowWhenContextClosed() throws InterruptedException {
    NotificationOutboxMapper mapper = mock(NotificationOutboxMapper.class);
    PushSubscriptionService subscriptionService = mock(PushSubscriptionService.class);
    List<DueOutboxRow> batch = dueRows(50);
    when(mapper.findDuePending(any(), any(), anyInt(), anyBoolean())).thenReturn(batch);
    PushTarget first = new PushTarget("https://fcm.googleapis.com/fcm/send/two-a", "p", "a");
    PushTarget second = new PushTarget("https://fcm.googleapis.com/fcm/send/two-b", "p", "a");
    stubRow(mapper, subscriptionService, List.of(first, second));
    CountDownLatch firstSendStarted = new CountDownLatch(1);
    CountDownLatch resumeSend = new CountDownLatch(1);
    AtomicInteger channelCalls = new AtomicInteger();
    List<String> sentEndpoints = new CopyOnWriteArrayList<>();
    PushChannel channel =
        (target, message) -> {
          sentEndpoints.add(target.endpoint());
          if (channelCalls.incrementAndGet() == 1) {
            firstSendStarted.countDown();
            await(resumeSend);
          }
          return PushResult.sent();
        };
    AnnotationConfigApplicationContext context =
        startContext(mapper, subscriptionService, channel, resumeSend);

    try {
      assertThat(firstSendStarted.await(5, TimeUnit.SECONDS)).isTrue();
      context.close();

      assertThat(channelCalls).hasValue(2);
      assertThat(sentEndpoints).containsExactlyInAnyOrder(first.endpoint(), second.endpoint());
      verify(mapper).markSent(any(), any());
      verify(mapper, never()).markRetry(anyLong(), anyInt(), any(), any());
    } finally {
      context.close();
    }
  }

  @Test
  @Timeout(10)
  @DisplayName("[NOT-04] 묶음의 마지막 행에서 컨텍스트가 닫히면 다음 묶음을 조회하지 않는다")
  void doesNotQueryNextBatchWhenContextClosedOnLastRowOfBatch() throws InterruptedException {
    NotificationOutboxMapper mapper = mock(NotificationOutboxMapper.class);
    PushSubscriptionService subscriptionService = mock(PushSubscriptionService.class);
    List<DueOutboxRow> batch = dueRows(50);
    when(mapper.findDuePending(any(), any(), anyInt(), anyBoolean()))
        .thenAnswer(invocation -> {
          Object after = invocation.getArgument(1);
          return after == null ? batch : List.of();
        });
    stubRow(mapper, subscriptionService, List.of(TARGET));
    CountDownLatch lastSendStarted = new CountDownLatch(1);
    CountDownLatch resumeSend = new CountDownLatch(1);
    AtomicInteger channelCalls = new AtomicInteger();
    PushChannel channel =
        (target, message) -> {
          if (channelCalls.incrementAndGet() == 50) {
            lastSendStarted.countDown();
            await(resumeSend);
          }
          return PushResult.sent();
        };
    AnnotationConfigApplicationContext context =
        startContext(mapper, subscriptionService, channel, resumeSend);

    try {
      assertThat(lastSendStarted.await(5, TimeUnit.SECONDS)).isTrue();
      context.close();

      assertThat(channelCalls).hasValue(50);
      verify(mapper, times(1)).findDuePending(any(), any(), anyInt(), anyBoolean());
    } finally {
      context.close();
    }
  }

  @Test
  @Timeout(5)
  @DisplayName("[NOT-04] 묶음의 마지막 행에서 인터럽트되면 다음 묶음을 조회하지 않는다")
  void doesNotQueryNextBatchWhenInterruptedOnLastRowOfBatch() {
    NotificationOutboxMapper mapper = mock(NotificationOutboxMapper.class);
    PushSubscriptionService subscriptionService = mock(PushSubscriptionService.class);
    List<DueOutboxRow> ids = dueRows(50);
    when(mapper.findDuePending(NOW, null, 50, false)).thenReturn(ids);
    stubRow(mapper, subscriptionService, List.of(TARGET));
    AtomicInteger calls = new AtomicInteger();
    PushChannel channel =
        (pushTarget, message) -> {
          if (calls.incrementAndGet() == 50) {
            Thread.currentThread().interrupt();
          }
          return PushResult.sent();
        };
    PushOutboxSender sender =
        new PushOutboxSender(mapper, subscriptionService, channel, PROPERTIES, CLOCK);

    try {
      sender.sendPending();
    } finally {
      Thread.interrupted();
    }

    assertThat(calls).hasValue(50);
    verify(mapper, times(1)).findDuePending(any(), any(), anyInt(), anyBoolean());
    verify(mapper).findDuePending(NOW, null, 50, false);
  }

  @Test
  @DisplayName("[NOT-04] 조회 뒤 시도 기록 전에 행이 PENDING이 아니게 바뀌면 보내지 않는다")
  void doesNotSendWhenAttemptRecordAffectsNoRows() {
    NotificationOutboxMapper mapper = mock(NotificationOutboxMapper.class);
    PushSubscriptionService subscriptionService = mock(PushSubscriptionService.class);
    when(mapper.findDuePending(NOW, null, 50, false)).thenReturn(dueRows(1));
    stubRow(mapper, subscriptionService, List.of(TARGET));
    when(mapper.recordAttempt(anyLong(), anyInt(), any())).thenReturn(0);
    AtomicInteger channelCalls = new AtomicInteger();
    PushChannel channel =
        (target, message) -> {
          channelCalls.incrementAndGet();
          return PushResult.sent();
        };
    PushOutboxSender sender =
        new PushOutboxSender(mapper, subscriptionService, channel, PROPERTIES, CLOCK);

    sender.sendPending();

    assertThat(channelCalls).hasValue(0);
    verify(mapper, never()).markSent(any(), any());
    verify(mapper, never()).markSkipped(any(), anyInt(), any());
    verify(mapper, never()).markRetry(anyLong(), anyInt(), any(), any());
    verify(mapper, never()).markFailed(anyLong(), anyInt(), any());
  }

  private static List<DueOutboxRow> dueRows(int count) {
    return LongStream.rangeClosed(1, count).mapToObj(id -> new DueOutboxRow(id, NOW)).toList();
  }

  private static void stubRow(
      NotificationOutboxMapper mapper,
      PushSubscriptionService subscriptionService,
      List<PushTarget> targets) {
    when(mapper.findSendRow(anyLong(), any()))
        .thenAnswer(invocation ->
            new NotificationOutboxSendRow(
                invocation.getArgument(0), 1L, 1L, "PENDING", 0, NOW, "문구", "ACTIVE"));
    when(mapper.recordAttempt(anyLong(), anyInt(), any())).thenReturn(1);
    when(subscriptionService.isPushEnabled(1L)).thenReturn(true);
    when(subscriptionService.subscriptions(1L)).thenReturn(targets);
  }

  private static AnnotationConfigApplicationContext startContext(
      NotificationOutboxMapper mapper,
      PushSubscriptionService subscriptionService,
      PushChannel channel,
      CountDownLatch resumeSend) {
    AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    Map<String, Object> properties = new HashMap<>();
    properties.put("farmlink.push.poll-ms", "10");
    properties.put("spring.task.scheduling.pool.size", "2");
    properties.put("spring.lifecycle.timeout-per-shutdown-phase", "3s");
    context
        .getEnvironment()
        .getPropertySources()
        .addFirst(new MapPropertySource("test", properties));
    context.register(
        SchedulingConfig.class,
        TaskSchedulingAutoConfiguration.class,
        LifecycleAutoConfiguration.class);
    context.registerBean(NotificationOutboxMapper.class, () -> mapper);
    context.registerBean(PushSubscriptionService.class, () -> subscriptionService);
    context.registerBean(PushChannel.class, () -> channel);
    context.registerBean(
        PushOutboxSender.class,
        () -> new PushOutboxSender(mapper, subscriptionService, channel, PROPERTIES, CLOCK));
    context.registerBean(CloseSignal.class, () -> new CloseSignal(resumeSend));
    context.refresh();
    return context;
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(5, TimeUnit.SECONDS)) {
        throw new IllegalStateException("컨텍스트 닫힘 신호를 기다리지 못했다");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  @Configuration
  @EnableScheduling
  static class SchedulingConfig {}

  static class CloseSignal implements SmartLifecycle {

    private final CountDownLatch resumeSend;
    private volatile boolean running;

    CloseSignal(CountDownLatch resumeSend) {
      this.resumeSend = resumeSend;
    }

    @Override
    public void start() {
      running = true;
    }

    @Override
    public void stop() {
      running = false;
      resumeSend.countDown();
    }

    @Override
    public boolean isRunning() {
      return running;
    }
  }
}
