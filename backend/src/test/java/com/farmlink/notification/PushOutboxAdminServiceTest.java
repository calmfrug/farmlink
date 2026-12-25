package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.notification.domain.NotificationOutboxAdminRow;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.domain.OutboxStatus;
import com.farmlink.notification.dto.OutboxItem;
import com.farmlink.notification.dto.OutboxSummary;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.notification.service.PushOutboxAdminService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PushOutboxAdminServiceTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final OffsetDateTime NOW_OFFSET =
      OffsetDateTime.of(2031, 4, 1, 12, 0, 0, 0, ZoneOffset.ofHours(9));
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00.789Z"), ZoneId.of("Asia/Seoul"));

  private final NotificationOutboxMapper mapper = mock(NotificationOutboxMapper.class);
  private final PushOutboxAdminService service = new PushOutboxAdminService(mapper, CLOCK);

  @Test
  @DisplayName("[NOT-05] summary는 고정 시각을 초 단위로 자른 뒤 7일 전 시각부터 센다")
  void summaryCountsFromSevenDaysBeforeFixedClockTime() {
    OutboxSummary expected = new OutboxSummary(1, 2, 3, 4);
    when(mapper.summary(NOW.minusDays(7))).thenReturn(expected);

    OutboxSummary summary = service.summary();

    verify(mapper).summary(NOW.minusDays(7));
    assertThat(summary).isEqualTo(expected);
  }

  @Test
  @DisplayName("[NOT-05] retry는 고정 시각을 초 단위로 잘라 발송 가능 시각과 다음 시도 시각으로 넘기고 결과의 nextAttemptAt이 그 시각이다")
  void retryUsesFixedClockTime() {
    when(mapper.retryFailed(7L, NOW)).thenReturn(1);
    when(mapper.findAdminRowById(7L))
        .thenReturn(
            new NotificationOutboxAdminRow(
                7L,
                3L,
                5L,
                NotificationType.APPLICATION_ACCEPTED,
                "문구",
                OutboxStatus.PENDING,
                0,
                NOW,
                NOW,
                null,
                null,
                NOW));

    OutboxItem item = service.retry(7L);

    verify(mapper).retryFailed(7L, NOW);
    assertThat(item.nextAttemptAt()).isEqualTo(NOW_OFFSET);
  }
}
