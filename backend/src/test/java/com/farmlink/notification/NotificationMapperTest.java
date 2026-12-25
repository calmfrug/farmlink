package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.notification.domain.NewNotification;
import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationRow;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.mapper.NotificationMapper;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.IntegrationTestBase;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class NotificationMapperTest extends IntegrationTestBase {

  private static final LocalDateTime AT = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  @Autowired NotificationMapper mapper;
  @Autowired NotificationService service;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("[NOT-01] 회원 id 3개로 insert하면 회원마다 한 행이 생기고 읽지 않은 상태다")
  void insertsOneRowPerMember() {
    mapper.insert(rows(List.of(101L, 102L, 103L), NotificationType.JOB_CANCELED, "문구", 7L));

    List<NotificationRow> rows =
        jdbc.queryForList("SELECT id FROM notification WHERE job_post_id = 7", Long.class).stream()
            .map(mapper::findById)
            .toList();
    assertThat(rows)
        .extracting(NotificationRow::memberId)
        .containsExactlyInAnyOrder(101L, 102L, 103L);
    assertThat(rows).extracting(NotificationRow::type).containsOnly(NotificationType.JOB_CANCELED);
    assertThat(rows).extracting(NotificationRow::readAt).containsOnlyNulls();
    assertThat(rows).extracting(NotificationRow::createdAt).containsOnly(AT);
  }

  @Test
  @DisplayName("[NOT-01] 없는 회원 id와 없는 공고 id로 notify해도 FK 오류 없이 저장된다")
  void savesWithoutParentRows() {
    service.notify(987_654L, NotificationType.APPLICATION_RECEIVED, 876_543L, 765_432L, "제목입니다");

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = 987654"
                    + " AND job_post_id = 876543 AND application_id = 765432",
                Long.class))
        .isEqualTo(1L);
  }

  @Test
  @DisplayName("[NOT-01] 최대 길이 제목으로 가장 긴 문구의 종류를 notify해도 message가 잘리지 않고 저장된다")
  void longestMessageIsStoredWhole() {
    String title = "가".repeat(100);
    NotificationType longest =
        java.util.Arrays.stream(NotificationType.values())
            .max(java.util.Comparator.comparingInt(type -> type.message(title).length()))
            .orElseThrow();

    service.notify(515_151L, longest, 9L, null, title);

    assertThat(
            jdbc.queryForObject(
                "SELECT message FROM notification WHERE member_id = 515151", String.class))
        .isEqualTo(longest.message(title))
        .contains(title);
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("[NOT-02] 트랜잭션 없이 notify와 notifyAll을 부르면 예외가 나고 알림 행이 생기지 않는다")
  void notifyWithoutTransactionIsRejected() {
    try {
      assertThatThrownBy(
              () -> service.notify(424_242L, NotificationType.JOB_CANCELED, 9L, null, "제목"))
          .isInstanceOf(IllegalTransactionStateException.class);
      assertThatThrownBy(
              () -> service.notifyAll(List.of(424_242L), NotificationType.JOB_CANCELED, 9L, "제목"))
          .isInstanceOf(IllegalTransactionStateException.class);
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification WHERE member_id = 424242", Long.class))
          .isZero();
    } finally {
      jdbc.update("DELETE FROM notification WHERE member_id = 424242");
    }
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("[NOT-02] 트랜잭션 없이 notifyEach를 부르면 예외가 나고 알림 행이 생기지 않는다")
  void notifyEachWithoutTransactionIsRejected() {
    assertThatThrownBy(() ->
            service.notifyEach(
                NotificationType.AUTO_ATTENDANCE_SOON,
                List.of(new NotificationDraft(424_243L, 9L, 10L, "제목", "AUTO_ATTENDANCE_SOON:10"))))
        .isInstanceOf(IllegalTransactionStateException.class);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = 424243", Long.class))
        .isZero();
  }

  @Test
  @DisplayName("[NOT-02] notifyEach는 501건을 500건씩 넣고 outbox가 각자 자기 알림 id와 회원을 가리키며 초안 필드가 섞이지 않는다")
  void notifyEachInsertsAllRowsAndOutboxPairsNotificationId() {
    List<NotificationDraft> drafts =
        IntStream.rangeClosed(1, 501)
            .mapToObj(i ->
                new NotificationDraft(
                    800_000L + i,
                    810_000L + i,
                    820_000L + i,
                    "공고 " + i,
                    "AUTO_ATTENDANCE_SOON:" + (820_000L + i)))
            .toList();

    service.notifyEach(NotificationType.AUTO_ATTENDANCE_SOON, drafts);

    List<Map<String, Object>> notifications =
        jdbc.queryForList(
            "SELECT id, member_id, type, message, job_post_id, application_id, dedupe_key"
                + " FROM notification WHERE member_id BETWEEN 800001 AND 800501 ORDER BY member_id");
    assertThat(notifications).hasSize(501);
    Map<Long, Long> memberByNotificationId =
        notifications.stream()
            .collect(
                Collectors.toMap(row -> (Long) row.get("id"), row -> (Long) row.get("member_id")));
    for (int i = 0; i < drafts.size(); i++) {
      NotificationDraft draft = drafts.get(i);
      assertThat(notifications.get(i))
          .containsEntry("member_id", draft.memberId())
          .containsEntry("type", "AUTO_ATTENDANCE_SOON")
          .containsEntry("message", NotificationType.AUTO_ATTENDANCE_SOON.message(draft.jobTitle()))
          .containsEntry("job_post_id", draft.jobPostId())
          .containsEntry("application_id", draft.applicationId())
          .containsEntry("dedupe_key", draft.dedupeKey());
    }

    List<Map<String, Object>> outboxRows =
        jdbc.queryForList(
            "SELECT o.notification_id, o.member_id, o.type, n.member_id AS notification_member_id"
                + " FROM notification_outbox o JOIN notification n ON n.id = o.notification_id"
                + " WHERE n.member_id BETWEEN 800001 AND 800501 ORDER BY n.member_id");
    assertThat(outboxRows).hasSize(501);
    assertThat(outboxRows).extracting(row -> row.get("notification_id")).doesNotHaveDuplicates();
    assertThat(memberByNotificationId).hasSize(501);
    for (Map<String, Object> outbox : outboxRows) {
      Long notificationId = (Long) outbox.get("notification_id");
      assertThat(outbox)
          .containsEntry("type", "AUTO_ATTENDANCE_SOON")
          .containsEntry("member_id", memberByNotificationId.get(notificationId))
          .containsEntry("notification_member_id", memberByNotificationId.get(notificationId));
    }
  }

  @Test
  @DisplayName("[NOT-02] notifyEach는 이미 커밋된 같은 키의 초안만 빼고 나머지 알림과 outbox를 넣으며 기존 알림은 그대로 둔다")
  void notifyEachSkipsExistingDedupeKey() {
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, dedupe_key, created_at)"
            + " VALUES (839999, 'AUTO_ATTENDANCE_SOON', '기존 알림', 'AUTO_ATTENDANCE_SOON:840501', NOW())");
    List<NotificationDraft> drafts =
        IntStream.rangeClosed(1, 501)
            .mapToObj(i ->
                new NotificationDraft(
                    830_000L + i, 1L, 840_000L + i, "공고", "AUTO_ATTENDANCE_SOON:" + (840_000L + i)))
            .toList();

    service.notifyEach(NotificationType.AUTO_ATTENDANCE_SOON, drafts);

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE dedupe_key = 'AUTO_ATTENDANCE_SOON:840501'",
                Long.class))
        .isEqualTo(1L);
    assertThat(
            jdbc.queryForObject(
                "SELECT message FROM notification WHERE dedupe_key = 'AUTO_ATTENDANCE_SOON:840501'",
                String.class))
        .isEqualTo("기존 알림");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id BETWEEN 830001 AND 830501",
                Long.class))
        .isEqualTo(500L);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE member_id BETWEEN 830001 AND 830501",
                Long.class))
        .isEqualTo(500L);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox o"
                    + " JOIN notification n ON n.id = o.notification_id"
                    + " WHERE n.dedupe_key = 'AUTO_ATTENDANCE_SOON:840501'",
                Long.class))
        .isZero();
  }

  @Test
  @DisplayName("[NOT-02] notifyEach는 같은 호출 안에서 키가 겹치면 처음 초안만 남기고 나머지 키의 알림과 outbox는 그대로 넣는다")
  void notifyEachKeepsFirstDraftForDuplicateKeysInSameCall() {
    List<NotificationDraft> drafts = new java.util.ArrayList<>();
    drafts.add(new NotificationDraft(850_001L, 1L, 860_001L, "공고", "DUP"));
    drafts.add(new NotificationDraft(850_002L, 1L, 860_002L, "공고", "DUP"));
    for (int i = 1; i <= 499; i++) {
      drafts.add(new NotificationDraft(850_002L + i, 1L, 860_002L + i, "공고", "KEY:" + i));
    }
    drafts.add(new NotificationDraft(850_003L, 1L, 860_503L, "공고", "DUP"));

    service.notifyEach(NotificationType.AUTO_ATTENDANCE_SOON, drafts);

    assertThat(
            jdbc.queryForList(
                "SELECT member_id FROM notification WHERE dedupe_key = 'DUP'", Long.class))
        .containsExactly(850_001L);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id BETWEEN 850001 AND 850501",
                Long.class))
        .isEqualTo(500L);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE member_id BETWEEN 850001 AND 850501",
                Long.class))
        .isEqualTo(500L);
  }

  @Test
  @DisplayName("[NOT-01] 읽은 알림에 markRead를 다른 시각으로 다시 부르면 0을 돌려주고 read_at이 그대로다")
  void markReadKeepsFirstReadAt() {
    mapper.insert(rows(List.of(201L), NotificationType.JOB_CANCELED, "문구", 7L));
    Long id = jdbc.queryForObject("SELECT id FROM notification WHERE member_id = 201", Long.class);
    LocalDateTime first = AT.plusHours(1);

    assertThat(mapper.markRead(id, first)).isEqualTo(1);
    assertThat(mapper.markRead(id, AT.plusHours(2))).isZero();

    assertThat(mapper.findById(id).readAt()).isEqualTo(first);
  }

  @Test
  @DisplayName(
      "[NOT-01] 읽은 알림과 안 읽은 알림의 id를 함께 markReadByIds에 넘기면 안 읽은 알림만 바꾸고 읽은 알림의 read_at은 그대로다")
  void markReadByIdsKeepsFirstReadAt() {
    mapper.insert(rows(List.of(202L, 202L), NotificationType.JOB_CANCELED, "문구", 7L));
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM notification WHERE member_id = 202 ORDER BY id", Long.class);
    LocalDateTime first = AT.plusHours(1);
    mapper.markRead(ids.get(0), first);

    assertThat(mapper.markReadByIds(ids, AT.plusHours(2))).isEqualTo(1);

    assertThat(mapper.findById(ids.get(0)).readAt()).isEqualTo(first);
    assertThat(mapper.findById(ids.get(1)).readAt()).isEqualTo(AT.plusHours(2));
  }

  private static List<NewNotification> rows(
      List<Long> memberIds, NotificationType type, String message, Long jobPostId) {
    return memberIds.stream()
        .map(memberId -> NewNotification.of(memberId, type, message, jobPostId, null, AT))
        .toList();
  }
}
