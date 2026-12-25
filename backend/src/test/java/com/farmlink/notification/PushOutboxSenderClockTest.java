package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.notification.service.PushChannel;
import com.farmlink.notification.service.PushOutboxSender;
import com.farmlink.notification.service.PushSubscriptionService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PushOutboxSenderClockTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  @Test
  @DisplayName("[NOT-04] 발송기는 주입한 시계의 시각을 초 단위로 잘라 대기 행 조회에 넘긴다")
  void sendPendingUsesFixedClockTime() {
    NotificationOutboxMapper mapper = mock(NotificationOutboxMapper.class);
    when(mapper.findDuePendingIds(NOW, 0L, 50, false)).thenReturn(List.of());
    PushOutboxSender sender =
        new PushOutboxSender(
            mapper,
            mock(PushSubscriptionService.class),
            mock(PushChannel.class),
            new PushProperties(
                List.of("fcm.googleapis.com"), "", 9, "", "", List.of(1, 5, 30, 120), 1),
            CLOCK);

    sender.sendPending();

    verify(mapper).findDuePendingIds(NOW, 0L, 50, false);
  }

  @Test
  @DisplayName("[NOT-04] 동시 발송 수가 1보다 작으면 발송기를 만들지 못한다")
  void rejectsConcurrencyBelowOne() {
    PushProperties properties =
        new PushProperties(List.of("fcm.googleapis.com"), "", 9, "", "", List.of(1), 0);

    assertThatThrownBy(() ->
            new PushOutboxSender(
                mock(NotificationOutboxMapper.class),
                mock(PushSubscriptionService.class),
                mock(PushChannel.class),
                properties,
                CLOCK))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("farmlink.push.concurrency");
  }
}
