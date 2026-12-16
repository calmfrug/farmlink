package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.notification.domain.NewNotification;
import com.farmlink.notification.domain.NotificationRow;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.mapper.NotificationMapper;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.IntegrationTestBase;
import java.time.LocalDateTime;
import java.util.List;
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
  @DisplayName("[NOT-01] 읽은 알림에 markRead를 다른 시각으로 다시 부르면 0을 돌려주고 read_at이 그대로다")
  void markReadKeepsFirstReadAt() {
    mapper.insert(rows(List.of(201L), NotificationType.JOB_CANCELED, "문구", 7L));
    Long id = jdbc.queryForObject("SELECT id FROM notification WHERE member_id = 201", Long.class);
    LocalDateTime first = AT.plusHours(1);

    assertThat(mapper.markRead(id, first)).isEqualTo(1);
    assertThat(mapper.markRead(id, AT.plusHours(2))).isZero();

    assertThat(mapper.findById(id).readAt()).isEqualTo(first);
  }

  private static List<NewNotification> rows(
      List<Long> memberIds, NotificationType type, String message, Long jobPostId) {
    return memberIds.stream()
        .map(memberId -> NewNotification.of(memberId, type, message, jobPostId, null, AT))
        .toList();
  }
}
