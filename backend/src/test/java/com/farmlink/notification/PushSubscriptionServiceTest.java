package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.notification.dto.NotificationSetting;
import com.farmlink.notification.dto.PushSubscriptionRequest;
import com.farmlink.notification.mapper.PushSubscriptionMapper;
import com.farmlink.notification.service.PushSubscriptionService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PushSubscriptionServiceTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final String ENDPOINT = "https://fcm.googleapis.com/fcm/send/member";

  private final PushSubscriptionMapper mapper = mock(PushSubscriptionMapper.class);
  private final PushSubscriptionService service =
      new PushSubscriptionService(
          mapper,
          new PushProperties(
              List.of("fcm.googleapis.com"), "vapid-key", 9, "", "", List.of(1, 5, 30, 120), 1),
          CLOCK);

  @Test
  @DisplayName("[NOT-03] subscribe는 허용 호스트 endpoint를 고정 시각으로 업서트하고 현재 설정을 돌려준다")
  void subscribeUpsertsWithClockTime() {
    when(mapper.countByMember(7L)).thenReturn(1L);
    when(mapper.findPushEnabled(7L)).thenReturn(null);

    NotificationSetting setting =
        service.subscribe(7L, new PushSubscriptionRequest(ENDPOINT, "p256dh_key", "auth_key"));

    verify(mapper).upsertSubscription(7L, ENDPOINT, "p256dh_key", "auth_key", NOW);
    verify(mapper, never()).deleteOldest(7L, ENDPOINT, 1);
    assertThat(setting).isEqualTo(new NotificationSetting(true, 1));
  }

  @Test
  @DisplayName("[NOT-03] 구독 수가 7이면 넘은 2개를 지우도록 호출하고 현재 endpoint는 제외한다")
  void subscribeDeletesExcessOverLimit() {
    when(mapper.countByMember(7L)).thenReturn(7L, 5L);
    when(mapper.findPushEnabled(7L)).thenReturn(null);

    NotificationSetting setting =
        service.subscribe(7L, new PushSubscriptionRequest(ENDPOINT, "p256dh_key", "auth_key"));

    verify(mapper).upsertSubscription(7L, ENDPOINT, "p256dh_key", "auth_key", NOW);
    verify(mapper).deleteOldest(7L, ENDPOINT, 2);
    assertThat(setting).isEqualTo(new NotificationSetting(true, 5));
  }

  @Test
  @DisplayName("[NOT-03] updateSetting은 고정 시각으로 수신 설정을 업서트하고 현재 설정을 돌려준다")
  void updateSettingUpsertsWithClockTime() {
    when(mapper.findPushEnabled(7L)).thenReturn(false);

    NotificationSetting setting = service.updateSetting(7L, false);

    verify(mapper).upsertSetting(7L, false, NOW);
    assertThat(setting).isEqualTo(new NotificationSetting(false, 0));
  }
}
