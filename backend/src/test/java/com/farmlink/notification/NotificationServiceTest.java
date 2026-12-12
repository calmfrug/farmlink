package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.mapper.NotificationMapper;
import com.farmlink.notification.service.NotificationService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

class NotificationServiceTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final String TITLE = "사과 수확 일손 구합니다";

  private static final Map<NotificationType, String> MESSAGES =
      Map.ofEntries(
          Map.entry(NotificationType.APPLICATION_RECEIVED, "\"%s\" 공고에 새 지원이 들어왔습니다."),
          Map.entry(
              NotificationType.APPLICATION_ACCEPTED,
              "\"%s\" 공고 지원이 수락되었습니다. 내 지원에서 구인자 연락처를 확인하세요."),
          Map.entry(NotificationType.APPLICATION_REJECTED, "\"%s\" 공고 지원이 거절되었습니다."),
          Map.entry(NotificationType.APPLICATION_CANCELED_BY_WORKER, "\"%s\" 공고의 지원을 작업자가 취소했습니다."),
          Map.entry(NotificationType.APPLICATION_CANCELED_BY_POSTER, "\"%s\" 공고 지원을 구인자가 취소했습니다."),
          Map.entry(NotificationType.JOB_CANCELED, "\"%s\" 공고가 취소되어 지원도 함께 취소되었습니다."),
          Map.entry(NotificationType.JOB_APPROVED, "\"%s\" 공고가 승인되어 모집을 시작했습니다."),
          Map.entry(NotificationType.JOB_REJECTED, "\"%s\" 공고가 반려되었습니다. 사유를 확인하고 수정해 주세요."),
          Map.entry(NotificationType.QUESTION_RECEIVED, "\"%s\" 공고에 새 문의가 들어왔습니다."),
          Map.entry(NotificationType.QUESTION_ANSWERED, "\"%s\" 공고 문의에 답변이 달렸습니다."),
          Map.entry(NotificationType.SETTLEMENT_PAID, "\"%s\" 공고의 정산이 지급 완료로 표시되었습니다."),
          Map.entry(
              NotificationType.ATTENDANCE_NO_SHOW,
              "\"%s\" 공고 {workDate} 근무가 노쇼로 처리되었습니다. 출근을 신고했다면 내 지원에서 이의를 제기할 수 있습니다."),
          Map.entry(
              NotificationType.ATTENDANCE_DISPUTED,
              "\"%s\" 공고 {workDate} 근무의 노쇼 처리에 작업자가 이의를 제기했습니다. 관리자가 판정합니다."),
          Map.entry(
              NotificationType.DISPUTE_RESULT_TO_POSTER,
              "\"%s\" 공고 {workDate} 근무의 이의를 관리자가 {인정했습니다|기각했습니다}."),
          Map.entry(
              NotificationType.DISPUTE_RESULT_TO_WORKER,
              "\"%s\" 공고 {workDate} 근무의 이의를 관리자가 {인정했습니다|기각했습니다}."),
          Map.entry(
              NotificationType.AUTO_ATTENDANCE_SOON,
              "\"%s\" 공고에 처리하지 않은 근무가 있습니다. 하루 뒤 자동으로 출근 처리되니 출근 체크에서 확인해 주세요."));

  private final NotificationMapper mapper = mock(NotificationMapper.class);
  private final NotificationService service = new NotificationService(mapper, CLOCK);

  @ParameterizedTest
  @EnumSource(NotificationType.class)
  @DisplayName("[NOT-01] notify는 종류마다 SCREENS 알림 문구의 {title} 자리에 제목을 넣은 message를 한 행으로 저장한다")
  void notifyBuildsMessageFromType(NotificationType type) {
    service.notify(7L, type, 11L, 13L, TITLE);

    verify(mapper)
        .insert(
            eq(List.of(7L)),
            eq(type),
            eq(MESSAGES.get(type).formatted(TITLE)),
            eq(11L),
            eq(13L),
            eq(NOW));
  }

  @Test
  @DisplayName("[NOT-01] 문구 표는 알림 종류 전체를 덮는다")
  void messageTableCoversEveryType() {
    assertThat(MESSAGES.keySet()).containsExactlyInAnyOrder(NotificationType.values());
  }

  @Test
  @DisplayName("[NOT-01] notifyAll은 회원 id 3개를 INSERT 한 번으로 넘기고 applicationId는 null이다")
  void notifyAllInsertsOnce() {
    service.notifyAll(List.of(1L, 2L, 3L), NotificationType.JOB_CANCELED, 11L, TITLE);

    ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.forClass(Collection.class);
    verify(mapper)
        .insert(
            ids.capture(),
            eq(NotificationType.JOB_CANCELED),
            eq("\"" + TITLE + "\" 공고가 취소되어 지원도 함께 취소되었습니다."),
            eq(11L),
            eq(null),
            eq(NOW));
    assertThat(ids.getValue()).containsExactly(1L, 2L, 3L);
  }

  @Test
  @DisplayName("[NOT-01] notifyAll에 빈 목록을 주면 INSERT를 하지 않는다")
  void notifyAllWithEmptyListDoesNothing() {
    service.notifyAll(List.of(), NotificationType.JOB_CANCELED, 11L, TITLE);

    verifyNoInteractions(mapper);
  }
}
