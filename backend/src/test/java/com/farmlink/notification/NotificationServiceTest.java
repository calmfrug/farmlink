package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.notification.domain.NewNotification;
import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationOutboxRow;
import com.farmlink.notification.domain.NotificationRow;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.dto.UnreadCount;
import com.farmlink.notification.mapper.NotificationMapper;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.notification.service.NotificationService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

class NotificationServiceTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final LocalDateTime VISIBLE_FROM = LocalDateTime.of(2031, 1, 1, 0, 0);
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
          Map.entry(
              NotificationType.REMAINING_DAYS_CANCELED,
              "\"%s\" 공고의 남은 근무를 작업자가 취소했습니다. 처리하지 않은 지난 근무를 출근 체크에서 처리해 주세요."),
          Map.entry(NotificationType.APPLICATION_EXPIRED, "\"%s\" 공고 지원이 구인자의 답이 없어 자동으로 취소되었습니다."),
          Map.entry(
              NotificationType.APPLICATION_RECRUITING_CLOSED,
              "\"%s\" 공고 지원이 첫 작업일까지 수락되지 않아 자동으로 취소되었습니다."),
          Map.entry(NotificationType.JOB_CANCELED, "\"%s\" 공고가 취소되어 지원도 함께 취소되었습니다."),
          Map.entry(
              NotificationType.JOB_HIDDEN_TO_WORKER,
              "\"%s\" 공고를 관리자가 내렸습니다. 끝나지 않은 지원과 남은 근무일은 그대로이니 일하러 가기 전에 구인자에게 확인하세요."),
          Map.entry(NotificationType.JOB_HIDDEN, "\"%s\" 공고를 관리자가 내렸습니다. 사유를 확인해 주세요."),
          Map.entry(
              NotificationType.JOB_BLINDED,
              "\"%s\" 공고에 신고가 접수되어 관리자가 검토하고 있습니다. 검토하는 동안 검색에 나오지 않습니다."),
          Map.entry(NotificationType.JOB_UNBLINDED, "\"%s\" 공고가 다시 검색에 나옵니다."),
          Map.entry(
              NotificationType.SEEKER_POST_BLINDED,
              "\"%s\" 구직 글에 신고가 접수되어 관리자가 검토하고 있습니다. 검토하는 동안 검색에 나오지 않습니다."),
          Map.entry(NotificationType.SEEKER_POST_UNBLINDED, "\"%s\" 구직 글이 다시 검색에 나옵니다."),
          Map.entry(
              NotificationType.SEEKER_POST_HIDDEN, "\"%s\" 구직 글을 관리자가 내렸어요. 내 구직 글에서 사유를 확인해 주세요."),
          Map.entry(NotificationType.QUESTION_RECEIVED, "\"%s\" 공고에 새 문의가 들어왔습니다."),
          Map.entry(NotificationType.QUESTION_ANSWERED, "\"%s\" 공고 문의에 답변이 달렸습니다."),
          Map.entry(NotificationType.SETTLEMENT_PAID, "\"%s\" 공고의 정산이 지급 완료로 표시되었습니다."),
          Map.entry(
              NotificationType.ATTENDANCE_NO_SHOW,
              "\"%s\" 공고 {workDate} 근무가 노쇼로 처리되었습니다. 출근을 신고했다면 내 지원에서 이의를 제기할 수 있습니다."),
          Map.entry(
              NotificationType.ATTENDANCE_DISPUTED,
              "\"%s\" 공고 {workDate} 근무의 노쇼 처리에 작업자가 이의를 제기했습니다. 관리자가 판정합니다."),
          Map.entry(NotificationType.OFFER_RECEIVED, "\"%s\" 공고로 일 제안이 왔어요."),
          Map.entry(NotificationType.OFFER_CANCELED, "\"%s\" 공고의 일 제안을 구인자가 철회했어요."),
          Map.entry(NotificationType.OFFER_ACCEPTED, "\"%s\" 공고로 보낸 제안을 구직자가 수락했어요. 근무가 확정됐어요."),
          Map.entry(NotificationType.OFFER_DECLINED, "\"%s\" 공고로 보낸 제안을 구직자가 거절했어요."),
          Map.entry(
              NotificationType.DISPUTE_RESULT_TO_POSTER,
              "\"%s\" 공고 {workDate} 근무의 이의를 관리자가 {result}."),
          Map.entry(
              NotificationType.DISPUTE_RESULT_TO_WORKER,
              "\"%s\" 공고 {workDate} 근무의 이의를 관리자가 {result}."),
          Map.entry(
              NotificationType.AUTO_ATTENDANCE_SOON,
              "\"%s\" 공고에 처리하지 않은 근무가 있습니다. 하루 뒤 자동으로 출근 처리되니 출근 체크에서 확인해 주세요."),
          Map.entry(
              NotificationType.AUTO_ATTENDED,
              "\"%s\" 공고에 처리하지 않은 근무가 있어 자동으로 출근 처리했습니다. 지원자 관리에서 확인하세요."),
          Map.entry(
              NotificationType.BACKFILL_ACCEPTED_TO_WORKER,
              "\"%s\" 공고에 자리가 나서 지원이 자동으로 수락되었습니다. 내 지원에서 구인자 연락처를 확인하세요."),
          Map.entry(
              NotificationType.WEATHER_ALERT,
              "\"%s\" {workDate} 작업일에 {reason} 예보가 있어요. 공고에서 예보를 확인하세요."),
          Map.entry(NotificationType.WORK_REMINDER, "내일({workDate}) \"%s\" 일이 있어요. 시간과 장소를 확인하세요."),
          Map.entry(NotificationType.GRADE_UP, "등급이 올라 {grade} 등급이 되었습니다. 내 정보에서 다음 등급 기준을 확인하세요."),
          Map.entry(NotificationType.GRADE_DOWN, "등급이 내려가 {grade} 등급이 되었습니다. 내 정보에서 등급 기준을 확인하세요."),
          Map.entry(
              NotificationType.BACKFILL_ACCEPTED_TO_POSTER,
              "\"%s\" 공고에서 취소된 자리에 대기 지원 {count}건이 자동으로 수락되었습니다. 지원자 관리에서 확인하세요."));

  private final NotificationMapper mapper = mock(NotificationMapper.class);
  private final NotificationOutboxMapper outboxMapper = mock(NotificationOutboxMapper.class);
  private final NotificationService service =
      new NotificationService(
          mapper,
          outboxMapper,
          new PushProperties(
              List.of("fcm.googleapis.com"), "vapid-key", 9, "", "", List.of(1, 5, 30, 120), 1),
          CLOCK);

  @ParameterizedTest
  @EnumSource(NotificationType.class)
  @DisplayName("[NOT-01] notify는 종류마다 SCREENS 알림 문구의 {title} 자리에 제목을 넣은 message를 한 행으로 저장한다")
  void notifyBuildsMessageFromType(NotificationType type) {
    service.notify(7L, type, 11L, 13L, TITLE);

    assertInsertedRow(type, MESSAGES.get(type).formatted(TITLE));
  }

  @Test
  @DisplayName("[NOT-02] notify에 params를 주면 {workDate}를 그 값으로 바꾼 message를 주입한 Clock의 시각으로 저장한다")
  void notifyFillsParamsAndRecordsClockTime() {
    service.notify(
        7L, NotificationType.ATTENDANCE_NO_SHOW, 11L, 13L, TITLE, Map.of("workDate", "4/1"));

    assertInsertedRow(
        NotificationType.ATTENDANCE_NO_SHOW,
        "\"" + TITLE + "\" 공고 4/1 근무가 노쇼로 처리되었습니다. 출근을 신고했다면 내 지원에서 이의를 제기할 수 있습니다.");
  }

  @Test
  @DisplayName("[NOT-02] 공고 제목에 {workDate} 같은 글자가 있어도 제목은 그대로 남고 문구 자리만 바뀐다")
  void notifyKeepsPlaceholderLikeTitle() {
    String title = "사과 {workDate} 수확";

    service.notify(
        7L, NotificationType.ATTENDANCE_NO_SHOW, 11L, 13L, title, Map.of("workDate", "4/1"));

    assertInsertedRow(
        NotificationType.ATTENDANCE_NO_SHOW,
        "\"사과 {workDate} 수확\" 공고 4/1 근무가 노쇼로 처리되었습니다. 출근을 신고했다면 내 지원에서 이의를 제기할 수 있습니다.");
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

    ArgumentCaptor<List<NewNotification>> rows = ArgumentCaptor.forClass(List.class);
    verify(mapper).insert(rows.capture());
    assertThat(rows.getValue())
        .hasSize(3)
        .extracting(NewNotification::getMemberId)
        .containsExactly(1L, 2L, 3L);
    assertThat(rows.getValue())
        .allSatisfy(row -> {
          assertThat(row.getType()).isEqualTo(NotificationType.JOB_CANCELED);
          assertThat(row.getMessage()).isEqualTo("\"" + TITLE + "\" 공고가 취소되어 지원도 함께 취소되었습니다.");
          assertThat(row.getJobPostId()).isEqualTo(11L);
          assertThat(row.getApplicationId()).isNull();
          assertThat(row.getCreatedAt()).isEqualTo(NOW);
        });
  }

  @Test
  @DisplayName("[NOT-01] notifyAll에 빈 목록을 주면 INSERT를 하지 않는다")
  void notifyAllWithEmptyListDoesNothing() {
    service.notifyAll(List.of(), NotificationType.JOB_CANCELED, 11L, TITLE);

    verifyNoInteractions(mapper, outboxMapper);
  }

  @Test
  @DisplayName(
      "[NOT-02] notifyEach는 501건을 500건과 1건 두 번의 알림 INSERT와 두 번의 outbox INSERT로 나눠 넣고 초안 필드를 그대로 옮긴다")
  void notifyEachInsertsInBatchesOf500() {
    List<NotificationDraft> drafts =
        IntStream.rangeClosed(1, 501)
            .mapToObj(i ->
                new NotificationDraft(
                    1000L + i,
                    2000L + i,
                    3000L + i,
                    TITLE + i,
                    "AUTO_ATTENDANCE_SOON:" + (3000L + i)))
            .toList();

    service.notifyEach(NotificationType.AUTO_ATTENDANCE_SOON, drafts);

    ArgumentCaptor<List<NewNotification>> inserted = listCaptor();
    verify(mapper, times(2)).insert(inserted.capture());
    assertThat(inserted.getAllValues()).extracting(List::size).containsExactly(500, 1);
    List<NewNotification> notifications =
        inserted.getAllValues().stream().flatMap(List::stream).toList();
    assertThat(notifications)
        .extracting(NewNotification::getMemberId)
        .containsExactlyElementsOf(drafts.stream().map(NotificationDraft::memberId).toList());
    assertThat(notifications)
        .extracting(NewNotification::getJobPostId)
        .containsExactlyElementsOf(drafts.stream().map(NotificationDraft::jobPostId).toList());
    assertThat(notifications)
        .extracting(NewNotification::getApplicationId)
        .containsExactlyElementsOf(drafts.stream().map(NotificationDraft::applicationId).toList());
    assertThat(notifications)
        .extracting(NewNotification::getDedupeKey)
        .containsExactlyElementsOf(drafts.stream().map(NotificationDraft::dedupeKey).toList());
    assertThat(notifications)
        .extracting(NewNotification::getMessage)
        .containsExactlyElementsOf(
            drafts.stream()
                .map(d -> NotificationType.AUTO_ATTENDANCE_SOON.message(d.jobTitle()))
                .toList());
    assertThat(notifications)
        .extracting(NewNotification::getType)
        .containsOnly(NotificationType.AUTO_ATTENDANCE_SOON);
    assertThat(notifications).extracting(NewNotification::getCreatedAt).containsOnly(NOW);

    ArgumentCaptor<List<NotificationOutboxRow>> outbox = listCaptor();
    verify(outboxMapper, times(2)).insertAll(outbox.capture());
    assertThat(outbox.getAllValues()).extracting(List::size).containsExactly(500, 1);
    List<NotificationOutboxRow> outboxRows =
        outbox.getAllValues().stream().flatMap(List::stream).toList();
    assertThat(outboxRows)
        .extracting(NotificationOutboxRow::memberId)
        .containsExactlyElementsOf(drafts.stream().map(NotificationDraft::memberId).toList());
    assertThat(outboxRows)
        .extracting(NotificationOutboxRow::type)
        .containsOnly(NotificationType.AUTO_ATTENDANCE_SOON);
    assertThat(outboxRows).extracting(NotificationOutboxRow::sendAfter).containsOnly(NOW);
  }

  @Test
  @DisplayName(
      "[NOT-02] notifyEach는 params로 문구를 바꾸고 dedupe_key를 저장하며 batchCreated 종류의 send_after를 09:00으로 정한다")
  void notifyEachFillsParamsAndRecordsDedupeKeyAndSendAfter() {
    Clock morning = Clock.fixed(Instant.parse("2031-03-31T23:00:00Z"), ZoneId.of("Asia/Seoul"));
    NotificationMapper localMapper = mock(NotificationMapper.class);
    NotificationOutboxMapper localOutbox = mock(NotificationOutboxMapper.class);
    NotificationService morningService =
        new NotificationService(
            localMapper,
            localOutbox,
            new PushProperties(
                List.of("fcm.googleapis.com"), "vapid-key", 9, "", "", List.of(1, 5, 30, 120), 1),
            morning);
    Map<String, String> params = Map.of("workDate", "4/1", "reason", "강풍");
    NotificationDraft draft =
        new NotificationDraft(7L, 11L, 13L, TITLE, params, "WEATHER_ALERT:11:2031-04-01:7");

    morningService.notifyEach(NotificationType.WEATHER_ALERT, List.of(draft));

    ArgumentCaptor<List<NewNotification>> inserted = listCaptor();
    verify(localMapper).insert(inserted.capture());
    assertThat(inserted.getValue())
        .singleElement()
        .satisfies(row -> {
          assertThat(row.getMemberId()).isEqualTo(7L);
          assertThat(row.getType()).isEqualTo(NotificationType.WEATHER_ALERT);
          assertThat(row.getMessage())
              .isEqualTo(NotificationType.WEATHER_ALERT.message(TITLE, params));
          assertThat(row.getJobPostId()).isEqualTo(11L);
          assertThat(row.getApplicationId()).isEqualTo(13L);
          assertThat(row.getDedupeKey()).isEqualTo("WEATHER_ALERT:11:2031-04-01:7");
          assertThat(row.getCreatedAt()).isEqualTo(LocalDateTime.of(2031, 4, 1, 8, 0));
        });
    ArgumentCaptor<List<NotificationOutboxRow>> outbox = listCaptor();
    verify(localOutbox).insertAll(outbox.capture());
    assertThat(outbox.getValue())
        .singleElement()
        .satisfies(row -> {
          assertThat(row.memberId()).isEqualTo(7L);
          assertThat(row.type()).isEqualTo(NotificationType.WEATHER_ALERT);
          assertThat(row.sendAfter()).isEqualTo(LocalDateTime.of(2031, 4, 1, 9, 0));
        });
  }

  @Test
  @DisplayName("[NOT-02] notifyEach에 빈 목록을 주면 알림과 outbox INSERT를 하지 않는다")
  void notifyEachWithEmptyListDoesNothing() {
    service.notifyEach(NotificationType.AUTO_ATTENDANCE_SOON, List.of());

    verifyNoInteractions(mapper, outboxMapper);
  }

  @Test
  @DisplayName("[NOT-02] notifyEach는 키가 하나도 없는 초안만 있으면 사전 조회를 하지 않고 모두 INSERT한다")
  void notifyEachDoesNotQueryExistingKeysWhenNoDraftHasKey() {
    List<NotificationDraft> drafts =
        List.of(
            new NotificationDraft(7L, 11L, 13L, TITLE, (String) null),
            new NotificationDraft(8L, 12L, 14L, TITLE, (String) null));

    service.notifyEach(NotificationType.JOB_CANCELED, drafts);

    verify(mapper, never()).findExistingDedupeKeys(any());
    verify(mapper).insert(any());
    verify(outboxMapper).insertAll(any());
  }

  @Test
  @DisplayName("[NOT-02] notifyEach는 키가 있어도 중복이 없으면 사전 조회를 하지 않는다")
  void notifyEachDoesNotQueryExistingKeysWhenKeysDoNotCollide() {
    List<NotificationDraft> drafts =
        List.of(
            new NotificationDraft(7L, 11L, 13L, TITLE, "AUTO_ATTENDANCE_SOON:13"),
            new NotificationDraft(8L, 12L, 14L, TITLE, "AUTO_ATTENDANCE_SOON:14"));

    service.notifyEach(NotificationType.AUTO_ATTENDANCE_SOON, drafts);

    verify(mapper, never()).findExistingDedupeKeys(any());
    verify(mapper).insert(any());
    verify(outboxMapper).insertAll(any());
  }

  @Test
  @DisplayName("[NOT-02] notifyEach는 다시 넣기에서도 유일 위반이 나면 그대로 던지며 outbox를 넣지 않는다")
  void notifyEachPropagatesDuplicateKey() {
    doThrow(new org.springframework.dao.DuplicateKeyException("중복")).when(mapper).insert(any());
    NotificationDraft draft = new NotificationDraft(7L, 11L, 13L, TITLE, "AUTO_ATTENDANCE_SOON:13");

    assertThatThrownBy(
            () -> service.notifyEach(NotificationType.AUTO_ATTENDANCE_SOON, List.of(draft)))
        .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    verify(mapper, times(2)).insert(any());
    verifyNoInteractions(outboxMapper);
  }

  @SuppressWarnings("unchecked")
  private static <T> ArgumentCaptor<List<T>> listCaptor() {
    return ArgumentCaptor.forClass(List.class);
  }

  @Test
  @DisplayName("[NOT-01] markRead는 안 읽은 본인 알림에 주입한 Clock의 시각을 읽은 시각으로 기록한다")
  void markReadRecordsClockTime() {
    when(mapper.findById(5L)).thenReturn(row(5L, 7L, null));

    service.markRead(5L, 7L);

    verify(mapper).markRead(5L, NOW);
  }

  @Test
  @DisplayName("[NOT-01] markRead는 이미 읽은 알림의 읽은 시각을 다시 쓰지 않는다")
  void markReadSkipsAlreadyRead() {
    when(mapper.findById(5L)).thenReturn(row(5L, 7L, NOW.minusDays(1)));

    assertThat(service.markRead(5L, 7L).read()).isTrue();

    verify(mapper, never()).markRead(any(), any());
  }

  @Test
  @DisplayName("[NOT-01] 다른 회원의 알림을 markRead하면 FORBIDDEN이고 저장하지 않는다")
  void markReadOfOthersIsForbidden() {
    when(mapper.findById(5L)).thenReturn(row(5L, 8L, null));

    assertThatThrownBy(() -> service.markRead(5L, 7L))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    verify(mapper, never()).markRead(any(), any());
  }

  @Test
  @DisplayName("[NOT-01] 없는 알림을 markRead하면 NOT_FOUND다")
  void markReadOfMissingIsNotFound() {
    assertThatThrownBy(() -> service.markRead(5L, 7L))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  @Test
  @DisplayName(
      "[NOT-01] markAllRead는 오늘 기준 90일 안에 만든 본인의 안 읽은 알림 id를 잠그지 않고 고른 뒤 그 id에 주입한 Clock의 시각을 기록한다")
  void markAllReadRecordsClockTime() {
    when(mapper.findUnreadIds(7L, VISIBLE_FROM)).thenReturn(List.of(3L, 4L));

    service.markAllRead(7L);

    verify(mapper).markReadByIds(List.of(3L, 4L), NOW);
  }

  @Test
  @DisplayName("[NOT-01] 안 읽은 알림이 없으면 markAllRead는 아무것도 바꾸지 않는다")
  void markAllReadWithoutUnreadWritesNothing() {
    service.markAllRead(7L);

    verify(mapper, never()).markReadByIds(any(), any());
  }

  @Test
  @DisplayName(
      "[NOT-01] 오늘 기준 만든 날짜 + 90일이 어제 이하인 알림(보관 기간이 지나 지울 수 있는 알림)을 markRead하면 NOT_FOUND이고, 하루 늦게 만든 알림은 읽음 처리한다")
  void markReadOfExpiredIsNotFound() {
    when(mapper.findById(5L))
        .thenReturn(
            new NotificationRow(
                5L,
                7L,
                NotificationType.JOB_CANCELED,
                "문구",
                11L,
                null,
                null,
                VISIBLE_FROM.minusSeconds(1)));
    when(mapper.findById(6L))
        .thenReturn(
            new NotificationRow(
                6L, 7L, NotificationType.JOB_CANCELED, "문구", 11L, null, null, VISIBLE_FROM));

    assertThatThrownBy(() -> service.markRead(5L, 7L))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    service.markRead(6L, 7L);

    verify(mapper, never()).markRead(eq(5L), any());
    verify(mapper).markRead(6L, NOW);
  }

  @Test
  @DisplayName("[NOT-01] 목록과 안 읽은 수는 오늘 기준 90일 안에 만든 알림만 조회한다")
  void listAndUnreadCountSeeOnlyVisibleRows() {
    when(mapper.findByMember(7L, VISIBLE_FROM, 20, 0L)).thenReturn(List.of());
    when(mapper.countUnread(7L, VISIBLE_FROM)).thenReturn(4L);

    service.list(7L, new PageRequest(0, 20));

    assertThat(service.countUnread(7L)).isEqualTo(new UnreadCount(4L));
    verify(mapper).findByMember(7L, VISIBLE_FROM, 20, 0L);
  }

  private void assertInsertedRow(NotificationType type, String message) {
    ArgumentCaptor<List<NewNotification>> rows = ArgumentCaptor.forClass(List.class);
    verify(mapper).insert(rows.capture());
    assertThat(rows.getValue())
        .singleElement()
        .satisfies(row -> {
          assertThat(row.getMemberId()).isEqualTo(7L);
          assertThat(row.getType()).isEqualTo(type);
          assertThat(row.getMessage()).isEqualTo(message);
          assertThat(row.getJobPostId()).isEqualTo(11L);
          assertThat(row.getApplicationId()).isEqualTo(13L);
          assertThat(row.getCreatedAt()).isEqualTo(NOW);
        });
  }

  private static NotificationRow row(long id, long memberId, LocalDateTime readAt) {
    return new NotificationRow(
        id, memberId, NotificationType.JOB_CANCELED, "문구", 11L, null, readAt, NOW.minusDays(2));
  }
}
