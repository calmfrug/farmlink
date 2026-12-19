package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class PushOutboxSenderClockTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  @Test
  @DisplayName("[NOT-04] 발송기는 주입한 시계의 시각을 초 단위로 잘라 대기 행 조회에 넘긴다")
  void sendPendingUsesFixedClockTime() {
    NotificationOutboxMapper mapper = mock(NotificationOutboxMapper.class);
    when(mapper.findDuePendingIds(NOW, 0L, 50)).thenReturn(List.of());
    PushOutboxSender sender =
        new PushOutboxSender(
            mapper,
            mock(PushSubscriptionService.class),
            mock(PushChannel.class),
            new PushProperties(
                List.of("fcm.googleapis.com"), "", 9, "", "", List.of(1, 5, 30, 120)),
            CLOCK);

    sender.sendPending();

    verify(mapper).findDuePendingIds(NOW, 0L, 50);
  }

  @Test
  @Timeout(5)
  @DisplayName("[NOT-04] 묶음의 마지막 행에서 인터럽트되면 다음 묶음을 조회하지 않는다")
  void doesNotQueryNextBatchWhenInterruptedOnLastRowOfBatch() {
    NotificationOutboxMapper mapper = mock(NotificationOutboxMapper.class);
    PushSubscriptionService subscriptionService = mock(PushSubscriptionService.class);
    PushTarget target = new PushTarget("https://fcm.googleapis.com/fcm/send/last-row", "p", "a");
    List<Long> ids = LongStream.rangeClosed(1, 50).boxed().toList();
    when(mapper.findDuePendingIds(NOW, 0L, 50)).thenReturn(ids);
    when(mapper.findSendRow(anyLong()))
        .thenAnswer(invocation ->
            new NotificationOutboxSendRow(
                invocation.getArgument(0), 1L, 1L, "PENDING", 0, "문구", "ACTIVE"));
    when(subscriptionService.isPushEnabled(1L)).thenReturn(true);
    when(subscriptionService.subscriptions(1L)).thenReturn(List.of(target));
    AtomicInteger calls = new AtomicInteger();
    PushChannel channel =
        (pushTarget, message) -> {
          if (calls.incrementAndGet() == 50) {
            Thread.currentThread().interrupt();
          }
          return PushResult.sent();
        };
    PushOutboxSender sender =
        new PushOutboxSender(
            mapper,
            subscriptionService,
            channel,
            new PushProperties(
                List.of("fcm.googleapis.com"), "", 9, "", "", List.of(1, 5, 30, 120)),
            CLOCK);

    try {
      sender.sendPending();
      Thread.interrupted();
    } finally {
      Thread.interrupted();
    }

    assertThat(calls).hasValue(50);
    verify(mapper, times(1)).findDuePendingIds(any(), anyLong(), anyInt());
    verify(mapper).findDuePendingIds(NOW, 0L, 50);
  }
}
