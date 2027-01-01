package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.notification.domain.NotificationType;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NotificationTypeTest {

  private static final List<String> EXTERNAL_NAMES =
      List.of(
          "APPLICATION_RECEIVED",
          "APPLICATION_ACCEPTED",
          "APPLICATION_REJECTED",
          "APPLICATION_CANCELED_BY_WORKER",
          "APPLICATION_CANCELED_BY_POSTER",
          "REMAINING_DAYS_CANCELED",
          "JOB_CANCELED",
          "JOB_HIDDEN",
          "JOB_HIDDEN_TO_WORKER",
          "SEEKER_POST_HIDDEN",
          "SETTLEMENT_PAID",
          "ATTENDANCE_NO_SHOW",
          "ATTENDANCE_DISPUTED",
          "DISPUTE_RESULT_TO_POSTER",
          "DISPUTE_RESULT_TO_WORKER",
          "OFFER_RECEIVED",
          "OFFER_ACCEPTED",
          "BACKFILL_ACCEPTED_TO_WORKER",
          "APPLICATION_EXPIRED",
          "APPLICATION_RECRUITING_CLOSED",
          "AUTO_ATTENDANCE_SOON",
          "WORK_REMINDER",
          "WEATHER_ALERT");

  @Test
  @DisplayName("[NOT-04] enum 전체에서 외부로 보내는 종류는 API의 외부 알림 목록 중 현재 있는 23개와 정확히 같다")
  void externalTypesMatchApiList() {
    List<String> external =
        Arrays.stream(NotificationType.values())
            .filter(NotificationType::external)
            .map(Enum::name)
            .toList();

    assertThat(external).containsExactlyInAnyOrderElementsOf(EXTERNAL_NAMES);
  }

  @Test
  @DisplayName(
      "[NOT-04] 일 배치가 만드는 종류는 AUTO_ATTENDANCE_SOON, APPLICATION_EXPIRED, APPLICATION_RECRUITING_CLOSED, WORK_REMINDER, WEATHER_ALERT 다섯뿐이다")
  void batchCreatedTypesAreExactlyFive() {
    List<String> batch =
        Arrays.stream(NotificationType.values())
            .filter(NotificationType::batchCreated)
            .map(Enum::name)
            .toList();

    assertThat(batch)
        .containsExactlyInAnyOrder(
            "AUTO_ATTENDANCE_SOON",
            "APPLICATION_EXPIRED",
            "APPLICATION_RECRUITING_CLOSED",
            "WORK_REMINDER",
            "WEATHER_ALERT");
  }
}
