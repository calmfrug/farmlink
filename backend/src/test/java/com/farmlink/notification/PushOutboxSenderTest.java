package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.farmlink.notification.domain.PushMessage;
import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.notification.service.PushChannel;
import com.farmlink.notification.service.PushOutboxAdminService;
import com.farmlink.notification.service.PushOutboxSender;
import com.farmlink.notification.service.PushSubscriptionService;
import com.farmlink.notification.service.RecordingPushChannel;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.sql.PreparedStatement;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class PushOutboxSenderTest extends SpyBeansIntegrationTestBase {

  private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
  private static final LocalDateTime T0 = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired NotificationOutboxMapper outboxMapper;
  @Autowired PushSubscriptionService subscriptionService;
  @Autowired PushProperties pushProperties;
  @Autowired RecordingPushChannel recordingChannel;
  @Autowired PushOutboxSender scheduledSender;
  @Autowired PushOutboxAdminService outboxAdminService;

  @BeforeEach
  void setUp() {
    cleanup();
    recordingChannel.clear();
    setClock(T0);
  }

  @AfterEach
  void tearDown() {
    cleanup();
    recordingChannel.clear();
  }

  @Test
  @DisplayName("[NOT-04] 구독 두 개인 회원의 PENDING 행을 보내면 기록 채널에 메시지 두 건이 쌓이고 행은 SENT다")
  void sendsRecordedMessagePerSubscriptionAndMarksSent() {
    long memberId = insertMember("two-subs", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/two-a");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/two-b");
    long notificationId = insertNotification(memberId, "지원이 수락되었습니다.");
    long outboxId = insertOutbox(notificationId, memberId, T0, T0);

    scheduledSender.sendPending();

    assertThat(recordingChannel.messages())
        .hasSize(2)
        .allSatisfy(message -> {
          assertThat(message.title()).isEqualTo("farmlink");
          assertThat(message.body()).isEqualTo("지원이 수락되었습니다.");
          assertThat(message.tag()).isEqualTo("notification-" + notificationId);
          assertThat(message.url()).isEqualTo("/my/notifications");
        });
    assertThat(status(outboxId)).isEqualTo("SENT");
    assertThat(sentAt(outboxId)).isEqualTo(T0);
  }

  @Test
  @DisplayName("[NOT-04] send_after가 지금보다 뒤인 행은 보내지 않고 PENDING이다")
  void doesNotSendBeforeSendAfter() {
    long memberId = insertMember("future", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/future");
    long notificationId = insertNotification(memberId, "나중에 보낼 문구");
    long outboxId = insertOutbox(notificationId, memberId, T0.plusMinutes(1), T0);

    scheduledSender.sendPending();

    assertThat(recordingChannel.messages()).isEmpty();
    assertThat(status(outboxId)).isEqualTo("PENDING");
    assertThat(sentAt(outboxId)).isNull();
  }

  @Test
  @DisplayName("[NOT-04] 수신 설정이 꺼졌거나 구독이 없거나 정지·탈퇴 회원이거나 알림이 지워진 outbox는 SKIPPED다")
  void skipsIneligibleRows() {
    long disabled = insertMember("disabled", "ACTIVE");
    insertSubscription(disabled, "https://fcm.googleapis.com/fcm/send/disabled");
    jdbc.update(
        "INSERT INTO notification_setting (member_id, push_enabled, updated_at) VALUES (?, FALSE, ?)",
        disabled,
        T0);
    long disabledOutbox = insertOutbox(insertNotification(disabled, "꺼진 회원"), disabled, T0, T0);

    long noSubscription = insertMember("no-sub", "ACTIVE");
    long noSubscriptionOutbox =
        insertOutbox(insertNotification(noSubscription, "구독 없음"), noSubscription, T0, T0);

    long suspended = insertMember("suspended", "SUSPENDED");
    insertSubscription(suspended, "https://fcm.googleapis.com/fcm/send/suspended");
    long suspendedOutbox = insertOutbox(insertNotification(suspended, "정지 회원"), suspended, T0, T0);

    long withdrawn = insertMember("withdrawn", "WITHDRAWN");
    insertSubscription(withdrawn, "https://fcm.googleapis.com/fcm/send/withdrawn");
    long withdrawnOutbox = insertOutbox(insertNotification(withdrawn, "탈퇴 회원"), withdrawn, T0, T0);

    long deletedNotificationMember = insertMember("deleted-notification", "ACTIVE");
    insertSubscription(
        deletedNotificationMember, "https://fcm.googleapis.com/fcm/send/deleted-notification");
    long deletedNotificationId = insertNotification(deletedNotificationMember, "지워진 알림");
    long deletedOutbox = insertOutbox(deletedNotificationId, deletedNotificationMember, T0, T0);
    jdbc.update("DELETE FROM notification WHERE id = ?", deletedNotificationId);

    scheduledSender.sendPending();

    assertThat(recordingChannel.messages()).isEmpty();
    for (long outboxId :
        List.of(
            disabledOutbox,
            noSubscriptionOutbox,
            suspendedOutbox,
            withdrawnOutbox,
            deletedOutbox)) {
      assertThat(status(outboxId)).isEqualTo("SKIPPED");
      assertThat(sentAt(outboxId)).isNotNull();
    }
  }

  @Test
  @DisplayName("[NOT-04] 구독 A는 GONE, B는 SENT면 A를 지우고 행은 SENT다")
  void deletesGoneSubscriptionAndMarksSentWhenAnotherSucceeds() {
    long memberId = insertMember("gone-and-sent", "ACTIVE");
    String goneEndpoint = "https://fcm.googleapis.com/fcm/send/gone-a";
    String sentEndpoint = "https://fcm.googleapis.com/fcm/send/sent-b";
    insertSubscription(memberId, goneEndpoint);
    insertSubscription(memberId, sentEndpoint);
    long outboxId = insertOutbox(insertNotification(memberId, "일부만 성공"), memberId, T0, T0);
    PushChannel channel =
        (target, message) ->
            target.endpoint().equals(goneEndpoint) ? PushResult.gone() : PushResult.sent();

    sender(channel).sendPending();

    assertThat(endpoints(memberId)).containsExactly(sentEndpoint);
    assertThat(status(outboxId)).isEqualTo("SENT");
  }

  @Test
  @DisplayName("[NOT-04] 구독이 모두 GONE이면 모두 지우고 행은 SKIPPED다")
  void deletesAllGoneSubscriptionsAndMarksSkipped() {
    long memberId = insertMember("all-gone", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/all-gone-a");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/all-gone-b");
    long outboxId = insertOutbox(insertNotification(memberId, "모두 사라짐"), memberId, T0, T0);

    sender((target, message) -> PushResult.gone()).sendPending();

    assertThat(endpoints(memberId)).isEmpty();
    assertThat(status(outboxId)).isEqualTo("SKIPPED");
    assertThat(sentAt(outboxId)).isNotNull();
  }

  @Test
  @DisplayName("[NOT-04] 일시 실패는 1분·5분·30분·2시간 간격으로 재시도하고 5번째 뒤 FAILED다")
  void retriesWithGrowingBackoffThenFails() {
    long memberId = insertMember("retry", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/retry");
    long outboxId = insertOutbox(insertNotification(memberId, "다시 시도"), memberId, T0, T0);
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          return PushResult.retry("HTTP 503");
        });

    sender.sendPending();
    assertThat(attemptCount(outboxId)).isEqualTo(1);
    assertThat(status(outboxId)).isEqualTo("PENDING");
    assertThat(nextAttemptAt(outboxId)).isEqualTo(T0.plusMinutes(1));

    setClock(T0.plusSeconds(59));
    sender.sendPending();
    assertThat(sends).hasValue(1);
    assertThat(attemptCount(outboxId)).isEqualTo(1);
    assertThat(nextAttemptAt(outboxId)).isEqualTo(T0.plusMinutes(1));

    setClock(T0.plusMinutes(1));
    sender.sendPending();
    assertThat(attemptCount(outboxId)).isEqualTo(2);
    assertThat(nextAttemptAt(outboxId)).isEqualTo(T0.plusMinutes(6));

    setClock(T0.plusMinutes(6));
    sender.sendPending();
    assertThat(attemptCount(outboxId)).isEqualTo(3);
    assertThat(nextAttemptAt(outboxId)).isEqualTo(T0.plusMinutes(36));

    setClock(T0.plusMinutes(36));
    sender.sendPending();
    assertThat(attemptCount(outboxId)).isEqualTo(4);
    assertThat(nextAttemptAt(outboxId)).isEqualTo(T0.plusMinutes(156));

    setClock(T0.plusMinutes(156));
    sender.sendPending();
    assertThat(attemptCount(outboxId)).isEqualTo(5);
    assertThat(status(outboxId)).isEqualTo("FAILED");
    assertThat(lastError(outboxId)).isEqualTo("HTTP 503");
    assertThat(lastError(outboxId).length()).isLessThanOrEqualTo(100);

    setClock(T0.plusMinutes(300));
    sender.sendPending();
    assertThat(sends).hasValue(5);
    assertThat(status(outboxId)).isEqualTo("FAILED");
  }

  @Test
  @DisplayName("[NOT-04] A는 SENT, B는 RETRY면 다시 시도 때 두 구독 모두 같은 묶음 키로 보내고 B가 SENT면 행이 SENT다")
  void retriesWholeRowWithSameTagUntilEverySubscriptionSucceeds() {
    long memberId = insertMember("partial-retry", "ACTIVE");
    String endpointA = "https://fcm.googleapis.com/fcm/send/partial-a";
    String endpointB = "https://fcm.googleapis.com/fcm/send/partial-b";
    insertSubscription(memberId, endpointA);
    insertSubscription(memberId, endpointB);
    long notificationId = insertNotification(memberId, "부분 재시도");
    long outboxId = insertOutbox(notificationId, memberId, T0, T0);
    AtomicBoolean firstRun = new AtomicBoolean(true);
    List<String> sentTargets = new ArrayList<>();
    List<PushMessage> sentMessages = new ArrayList<>();
    PushChannel channel =
        (target, message) -> {
          sentTargets.add(target.endpoint());
          sentMessages.add(message);
          if (firstRun.get() && target.endpoint().equals(endpointB)) {
            return PushResult.retry("HTTP 503");
          }
          return PushResult.sent();
        };
    PushOutboxSender sender = sender(channel);

    sender.sendPending();

    assertThat(status(outboxId)).isEqualTo("PENDING");
    assertThat(attemptCount(outboxId)).isEqualTo(1);
    assertThat(sentTargets).containsExactlyInAnyOrder(endpointA, endpointB);
    assertThat(sentMessages)
        .extracting(PushMessage::tag)
        .containsOnly("notification-" + notificationId);

    firstRun.set(false);
    setClock(T0.plusMinutes(1));
    sender.sendPending();

    assertThat(sentTargets).containsExactlyInAnyOrder(endpointA, endpointB, endpointA, endpointB);
    assertThat(sentMessages)
        .hasSize(4)
        .extracting(PushMessage::tag)
        .containsOnly("notification-" + notificationId);
    assertThat(status(outboxId)).isEqualTo("SENT");
    assertThat(sentAt(outboxId)).isEqualTo(T0.plusMinutes(1));
    assertThat(attemptCount(outboxId)).isEqualTo(2);
  }

  @Test
  @DisplayName("[NOT-04] 첫 발송에 성공한 행은 SENT이고 시도 횟수는 1이다")
  void firstSuccessfulSendLeavesAttemptCountOne() {
    long memberId = insertMember("first-send", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/first-send");
    long outboxId = insertOutbox(insertNotification(memberId, "첫 성공"), memberId, T0, T0);

    sender((target, message) -> PushResult.sent()).sendPending();

    assertThat(status(outboxId)).isEqualTo("SENT");
    assertThat(attemptCount(outboxId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-04] 채널을 부르는 동안 DB를 읽으면 시도 횟수 1과 1분 뒤 next_attempt_at이 이미 기록되어 있다")
  void recordsAttemptBeforeCallingChannel() {
    long memberId = insertMember("record-before-send", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/record-before-send");
    long outboxId = insertOutbox(insertNotification(memberId, "보내기 전 기록"), memberId, T0, T0);
    AtomicInteger attemptDuringSend = new AtomicInteger(-1);
    AtomicReference<LocalDateTime> nextAttemptDuringSend = new AtomicReference<>();

    sender(
            (target, message) -> {
              attemptDuringSend.set(attemptCount(outboxId));
              nextAttemptDuringSend.set(nextAttemptAt(outboxId));
              return PushResult.sent();
            })
        .sendPending();

    assertThat(attemptDuringSend).hasValue(1);
    assertThat(nextAttemptDuringSend.get()).isEqualTo(T0.plusMinutes(1));
    assertThat(status(outboxId)).isEqualTo("SENT");
  }

  @Test
  @DisplayName("[NOT-04] 시도 기록을 포함한 모든 UPDATE가 실패하면 60건을 세 주기 돌아도 채널을 부르지 않는다")
  void doesNotSendWhenAttemptRecordFailsForAllRows() {
    long memberId = insertMember("all-update-fail", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/all-update-fail");
    List<Long> outboxIds = new ArrayList<>();
    for (int i = 0; i < 60; i++) {
      outboxIds.add(insertOutbox(insertNotification(memberId, "쓰기 실패 " + i), memberId, T0, T0));
    }
    AtomicInteger sends = new AtomicInteger();
    String trigger = "trg_push_outbox_test_fail_all_updates";
    try {
      migrationJdbc()
          .execute(
              "CREATE TRIGGER "
                  + trigger
                  + " BEFORE UPDATE ON notification_outbox FOR EACH ROW"
                  + " BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'update failed'; END");
      PushOutboxSender sender =
          sender((target, message) -> {
            sends.incrementAndGet();
            return PushResult.sent();
          });

      for (int cycle = 0; cycle < 3; cycle++) {
        sender.sendPending();
      }

      assertThat(sends).hasValue(0);
      assertThat(outboxIds)
          .allSatisfy(id -> {
            assertThat(status(id)).isEqualTo("PENDING");
            assertThat(attemptCount(id)).isZero();
          });

      migrationJdbc().execute("DROP TRIGGER " + trigger);
      sender.sendPending();

      assertThat(sends).hasValue(60);
      assertThat(outboxIds)
          .allSatisfy(id -> {
            assertThat(status(id)).isEqualTo("SENT");
            assertThat(attemptCount(id)).isEqualTo(1);
          });
    } finally {
      migrationJdbc().execute("DROP TRIGGER IF EXISTS " + trigger);
    }
  }

  @Test
  @DisplayName("[NOT-04] 시도 기록은 되고 SENT 쓰기만 실패하면 재시도 간격을 지켜 한 알림을 5번까지만 보내고 2시간 뒤 FAILED다")
  void recordsAttemptsWhenSentWriteFailsAndStopsAfterFiveSends() {
    long memberId = insertMember("sent-write-fails", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/sent-write-fails");
    long outboxId = insertOutbox(insertNotification(memberId, "결과 쓰기 실패"), memberId, T0, T0);
    AtomicInteger sends = new AtomicInteger();
    String trigger = "trg_push_outbox_test_fail_sent_only";
    try {
      migrationJdbc()
          .execute(
              "CREATE TRIGGER "
                  + trigger
                  + " BEFORE UPDATE ON notification_outbox FOR EACH ROW"
                  + " BEGIN IF NEW.status = 'SENT' THEN SIGNAL SQLSTATE '45000'"
                  + " SET MESSAGE_TEXT = 'sent write failed'; END IF; END");
      PushOutboxSender sender =
          sender((target, message) -> {
            sends.incrementAndGet();
            return PushResult.sent();
          });

      sender.sendPending();
      assertThat(sends).hasValue(1);
      assertThat(status(outboxId)).isEqualTo("PENDING");
      assertThat(attemptCount(outboxId)).isEqualTo(1);
      assertThat(nextAttemptAt(outboxId)).isEqualTo(T0.plusMinutes(1));

      sender.sendPending();
      assertThat(sends).hasValue(1);
      assertThat(attemptCount(outboxId)).isEqualTo(1);

      for (LocalDateTime retryTime :
          List.of(T0.plusMinutes(1), T0.plusMinutes(6), T0.plusMinutes(36), T0.plusMinutes(156))) {
        setClock(retryTime);
        sender.sendPending();
      }

      assertThat(sends).hasValue(5);
      assertThat(status(outboxId)).isEqualTo("PENDING");
      assertThat(attemptCount(outboxId)).isEqualTo(5);
      assertThat(nextAttemptAt(outboxId)).isEqualTo(T0.plusMinutes(276));

      setClock(T0.plusMinutes(276));
      sender.sendPending();

      assertThat(sends).hasValue(5);
      assertThat(status(outboxId)).isEqualTo("FAILED");
      assertThat(lastError(outboxId)).isEqualTo("결과 미확인");
      assertThat(attemptCount(outboxId)).isEqualTo(5);
    } finally {
      migrationJdbc().execute("DROP TRIGGER IF EXISTS " + trigger);
    }
  }

  @Test
  @DisplayName("[NOT-04] 5번 시도하고 결과를 쓰지 못한 행은 그 뒤 구독이 없어져도 SKIPPED가 아니라 FAILED다")
  void exhaustedRowBecomesFailedEvenWhenSubscriptionIsGone() {
    long memberId = insertMember("exhausted-no-sub", "ACTIVE");
    long outboxId = insertOutbox(insertNotification(memberId, "결과 미확인"), memberId, T0, T0);
    jdbc.update("UPDATE notification_outbox SET attempt_count = 5 WHERE id = ?", outboxId);

    scheduledSender.sendPending();

    assertThat(status(outboxId)).isEqualTo("FAILED");
    assertThat(lastError(outboxId)).isEqualTo("결과 미확인");
    assertThat(attemptCount(outboxId)).isEqualTo(5);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"SENT", "SKIPPED", "FAILED"})
  @DisplayName("[NOT-04] PENDING이 아닌 행에는 시도를 기록하지 않는다")
  void doesNotRecordAttemptWhenRowIsNotPending(String finishedStatus) {
    long memberId = insertMember("record-" + finishedStatus, "ACTIVE");
    long outboxId = insertOutbox(insertNotification(memberId, "끝난 행"), memberId, T0, T0);
    jdbc.update("UPDATE notification_outbox SET status = ? WHERE id = ?", finishedStatus, outboxId);

    int updated = outboxMapper.recordAttempt(outboxId, 1, T0.plusMinutes(1));

    assertThat(updated).isZero();
    assertThat(attemptCount(outboxId)).isZero();
    assertThat(nextAttemptAt(outboxId)).isEqualTo(T0);
  }

  @Test
  @DisplayName("[NOT-04] SENT인 행은 발송기를 다시 실행해도 보내지 않는다")
  void doesNotResendSentRow() {
    long memberId = insertMember("already-sent", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/already-sent");
    long outboxId = insertOutbox(insertNotification(memberId, "이미 보냄"), memberId, T0, T0);
    jdbc.update(
        "UPDATE notification_outbox SET status = 'SENT', sent_at = ? WHERE id = ?",
        T0.minusMinutes(1),
        outboxId);
    AtomicInteger sends = new AtomicInteger();

    sender(
            (target, message) -> {
              sends.incrementAndGet();
              return PushResult.sent();
            })
        .sendPending();

    assertThat(sends).hasValue(0);
    assertThat(status(outboxId)).isEqualTo("SENT");
  }

  @Test
  @DisplayName("[NOT-04] 채널이 예외를 던지는 행은 RETRY 처리되고 다음 정상 행은 SENT다")
  void channelExceptionMarksRowRetryAndContinuesWithNextRow() {
    long failingMember = insertMember("channel-exception", "ACTIVE");
    insertSubscription(failingMember, "https://fcm.googleapis.com/fcm/send/channel-exception");
    long failingOutbox =
        insertOutbox(insertNotification(failingMember, "예외"), failingMember, T0, T0);
    long normalMember = insertMember("channel-normal", "ACTIVE");
    insertSubscription(normalMember, "https://fcm.googleapis.com/fcm/send/channel-normal");
    long normalOutbox = insertOutbox(insertNotification(normalMember, "정상"), normalMember, T0, T0);
    PushChannel channel =
        (target, message) -> {
          if (target.endpoint().endsWith("channel-exception")) {
            throw new IllegalStateException("boom " + target.endpoint());
          }
          return PushResult.sent();
        };

    sender(channel).sendPending();

    assertThat(status(failingOutbox)).isEqualTo("PENDING");
    assertThat(attemptCount(failingOutbox)).isEqualTo(1);
    assertThat(lastError(failingOutbox)).isEqualTo("IllegalStateException");
    assertThat(nextAttemptAt(failingOutbox)).isEqualTo(T0.plusMinutes(1));
    assertThat(status(normalOutbox)).isEqualTo("SENT");
  }

  @Test
  @DisplayName("[NOT-04] 채널을 부르는 동안 활성 트랜잭션이 없다")
  void channelIsCalledOutsideTransaction() {
    long memberId = insertMember("outside-tx", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/outside-tx");
    long outboxId = insertOutbox(insertNotification(memberId, "트랜잭션 밖"), memberId, T0, T0);
    AtomicBoolean active = new AtomicBoolean(true);

    sender(
            (target, message) -> {
              active.set(TransactionSynchronizationManager.isActualTransactionActive());
              return PushResult.sent();
            })
        .sendPending();

    assertThat(active).isFalse();
    assertThat(AopUtils.isAopProxy(scheduledSender)).isFalse();
    assertThat(status(outboxId)).isEqualTo("SENT");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("statusChangeCases")
  @DisplayName("[NOT-04] 발송 중 행 상태가 PENDING이 아니게 바뀌면 결과를 쓰지 않는다")
  void doesNotOverwriteResultWhenStatusChangedDuringSend(
      String name, PushResult result, int initialAttempt, String changedStatus) {
    long memberId = insertMember("status-" + name, "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/status-" + name);
    long outboxId = insertOutbox(insertNotification(memberId, "상태 변경 " + name), memberId, T0, T0);
    if (initialAttempt > 0) {
      jdbc.update(
          "UPDATE notification_outbox SET attempt_count = ? WHERE id = ?",
          initialAttempt,
          outboxId);
    }
    LocalDateTime marker = T0.minusMinutes(5);
    AtomicBoolean changed = new AtomicBoolean(false);

    sender(
            (target, message) -> {
              if (changed.compareAndSet(false, true)) {
                jdbc.update(
                    "UPDATE notification_outbox SET status = ?, sent_at = ? WHERE id = ?",
                    changedStatus,
                    marker,
                    outboxId);
              }
              return result;
            })
        .sendPending();

    assertThat(status(outboxId)).isEqualTo(changedStatus);
    assertThat(attemptCount(outboxId)).isEqualTo(initialAttempt + 1);
    assertThat(lastError(outboxId)).isNull();
    assertThat(sentAt(outboxId)).isEqualTo(marker);
  }

  static Stream<Arguments> statusChangeCases() {
    return Stream.of(
        Arguments.of("sent", PushResult.sent(), 0, "FAILED"),
        Arguments.of("skipped", PushResult.gone(), 0, "SENT"),
        Arguments.of("retry", PushResult.retry("HTTP 503"), 0, "SENT"),
        Arguments.of("failed", PushResult.retry("HTTP 503"), 4, "SENT"));
  }

  @Test
  @DisplayName("[NOT-04] 발송 중 행 상태가 PENDING이 아니게 바뀌면 결과로 덮어쓰지 않는다")
  void doesNotOverwriteStatusChangedDuringSend() {
    long memberId = insertMember("status-changed", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/status-changed");
    long outboxId = insertOutbox(insertNotification(memberId, "상태 변경"), memberId, T0, T0);

    sender(
            (target, message) -> {
              jdbc.update(
                  "UPDATE notification_outbox SET status = 'FAILED' WHERE id = ?", outboxId);
              return PushResult.sent();
            })
        .sendPending();

    assertThat(status(outboxId)).isEqualTo("FAILED");
    assertThat(sentAt(outboxId)).isNull();
  }

  @Test
  @DisplayName("[NOT-04] 보내는 동안 시계가 3분 흐르면 재시도 시각은 결과를 쓸 때의 시각에 1분을 더한다")
  void readsClockAgainWhenWritingRetryTime() {
    long memberId = insertMember("slow-retry", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/slow-retry");
    long outboxId = insertOutbox(insertNotification(memberId, "느린 재시도"), memberId, T0, T0);

    sender(
            (target, message) -> {
              setClock(T0.plusMinutes(3));
              return PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(nextAttemptAt(outboxId)).isEqualTo(T0.plusMinutes(4));
  }

  @Test
  @DisplayName("[NOT-04] 보내는 동안 시계가 3분 흐르면 SENT의 sent_at은 결과를 쓸 때의 시각이다")
  void readsClockAgainWhenWritingSentTime() {
    long memberId = insertMember("slow-sent", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/slow-sent");
    long outboxId = insertOutbox(insertNotification(memberId, "느린 성공"), memberId, T0, T0);

    sender(
            (target, message) -> {
              setClock(T0.plusMinutes(3));
              return PushResult.sent();
            })
        .sendPending();

    assertThat(sentAt(outboxId)).isEqualTo(T0.plusMinutes(3));
  }

  @Test
  @DisplayName("[NOT-04] 채널이 인터럽트 표시를 세우면 남은 구독과 행을 처리하지 않고 결과를 쓰지 않는다")
  void stopsProcessingRemainingRowsAndSubscriptionsWhenInterrupted() {
    long firstMember = insertMember("interrupt-first", "ACTIVE");
    insertSubscription(firstMember, "https://fcm.googleapis.com/fcm/send/interrupt-first-a");
    insertSubscription(firstMember, "https://fcm.googleapis.com/fcm/send/interrupt-first-b");
    long firstOutbox = insertOutbox(insertNotification(firstMember, "첫 행"), firstMember, T0, T0);
    jdbc.update("UPDATE notification_outbox SET attempt_count = 4 WHERE id = ?", firstOutbox);
    long secondMember = insertMember("interrupt-second", "ACTIVE");
    insertSubscription(secondMember, "https://fcm.googleapis.com/fcm/send/interrupt-second");
    long secondOutbox = insertRetryOutbox(insertNotification(secondMember, "둘째 행"), secondMember);
    AtomicInteger channelCalls = new AtomicInteger();

    try {
      sender(
              (target, message) -> {
                channelCalls.incrementAndGet();
                Thread.currentThread().interrupt();
                return PushResult.retry("HTTP 503");
              })
          .sendPending();
      Thread.interrupted();

      assertThat(channelCalls).hasValue(1);
      assertThat(status(firstOutbox)).isEqualTo("PENDING");
      assertThat(attemptCount(firstOutbox)).isEqualTo(5);
      assertThat(lastError(firstOutbox)).isNull();
      assertThat(nextAttemptAt(firstOutbox)).isEqualTo(T0.plusMinutes(120));
      assertThat(status(secondOutbox)).isEqualTo("PENDING");
      assertThat(attemptCount(secondOutbox)).isEqualTo(1);
      assertThat(sentAt(secondOutbox)).isNull();
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  @DisplayName("[NOT-04] 일시 실패 오류 글은 100자로 잘라 last_error에 넣는다")
  void truncatesLastErrorTo100Characters() {
    long memberId = insertMember("long-error", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/long-error");
    long outboxId = insertOutbox(insertNotification(memberId, "긴 오류"), memberId, T0, T0);
    String longError = "E".repeat(150);

    sender((target, message) -> PushResult.retry(longError)).sendPending();

    assertThat(lastError(outboxId)).isEqualTo("E".repeat(100));
    assertThat(lastError(outboxId).length()).isEqualTo(100);
  }

  @Test
  @DisplayName("[NOT-04] 101건이면 sendPending 한 번에 모두 SENT이고 행마다 채널을 한 번씩 부른다")
  void sendsAllRowsAcrossBatchesInOneCycle() {
    long memberId = insertMember("many-rows", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/many-rows");
    List<Long> outboxIds = new ArrayList<>();
    List<String> sentTags = new ArrayList<>();
    List<String> expectedTags = new ArrayList<>();
    for (int i = 0; i < 101; i++) {
      long notificationId = insertNotification(memberId, "알림 " + i);
      outboxIds.add(insertOutbox(notificationId, memberId, T0, T0));
      expectedTags.add("notification-" + notificationId);
    }

    sender(
            (target, message) -> {
              sentTags.add(message.tag());
              return PushResult.sent();
            })
        .sendPending();

    assertThat(outboxIds).allSatisfy(id -> assertThat(status(id)).isEqualTo("SENT"));
    assertThat(sentTags).containsExactlyInAnyOrderElementsOf(expectedTags);
  }

  @Test
  @DisplayName(
      "[NOT-04] 51건이 구독 하나는 SENT 하나는 RETRY여도 보내는 동안 시계가 재시도 시각 뒤로 가도 한 주기에 행마다 한 번만 보내고 시도는 1이다")
  void retriesEachRowOncePerCycleEvenWhenClockMovesPastRetryTime() {
    long memberId = insertMember("retry-clock", "ACTIVE");
    String retryEndpoint = "https://fcm.googleapis.com/fcm/send/retry-clock";
    String sentEndpoint = "https://fcm.googleapis.com/fcm/send/retry-clock-sent";
    insertSubscription(memberId, retryEndpoint);
    insertSubscription(memberId, sentEndpoint);
    List<Long> outboxIds = new ArrayList<>();
    for (int i = 0; i < 51; i++) {
      long notificationId = insertNotification(memberId, "재시도 " + i);
      outboxIds.add(insertOutbox(notificationId, memberId, T0, T0));
    }
    AtomicInteger sends = new AtomicInteger();

    sender(
            (target, message) -> {
              setClock(T0.plusMinutes(2L * sends.incrementAndGet()));
              return target.endpoint().equals(sentEndpoint)
                  ? PushResult.sent()
                  : PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(sends).hasValue(102);
    assertThat(outboxIds)
        .allSatisfy(id -> {
          assertThat(status(id)).isEqualTo("PENDING");
          assertThat(attemptCount(id)).isEqualTo(1);
        });
  }

  @Test
  @DisplayName("[NOT-04] 재시도 알림이 연속 5건 일시 실패하면 그 주기의 재시도를 끝내고 남은 재시도 행은 시도 횟수를 늘리지 않는다")
  void stopsCycleAfterFiveConsecutiveFailedRows() {
    long memberId = insertMember("consecutive-limit", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/consecutive-limit");
    List<Long> outboxIds = new ArrayList<>();
    for (int i = 0; i < 7; i++) {
      long notificationId = insertNotification(memberId, "연속 실패 " + i);
      outboxIds.add(insertRetryOutbox(notificationId, memberId));
    }
    AtomicInteger sends = new AtomicInteger();

    sender(
            (target, message) -> {
              sends.incrementAndGet();
              return PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(sends).hasValue(5);
    for (long outboxId : outboxIds.subList(0, 5)) {
      assertThat(status(outboxId)).isEqualTo("PENDING");
      assertThat(attemptCount(outboxId)).isEqualTo(2);
    }
    for (long outboxId : outboxIds.subList(5, 7)) {
      assertThat(status(outboxId)).isEqualTo("PENDING");
      assertThat(attemptCount(outboxId)).isEqualTo(1);
      assertThat(nextAttemptAt(outboxId)).isEqualTo(T0);
    }
  }

  @Test
  @DisplayName("[NOT-04] 재시도가 연속 실패로 멈춘 주기 뒤 30초가 지나 성공하면 남은 재시도 행만 SENT가 되고 앞의 5건은 아직 보내지 않는다")
  void nextCycleSendsRemainingRowsAfterConsecutiveFailureStop() {
    long memberId = insertMember("limit-next-cycle", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/limit-next-cycle");
    List<Long> outboxIds = new ArrayList<>();
    for (int i = 0; i < 7; i++) {
      long notificationId = insertNotification(memberId, "다음 주기 " + i);
      outboxIds.add(insertRetryOutbox(notificationId, memberId));
    }
    AtomicBoolean succeed = new AtomicBoolean(false);
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          return succeed.get() ? PushResult.sent() : PushResult.retry("HTTP 503");
        });

    sender.sendPending();
    assertThat(sends).hasValue(5);

    succeed.set(true);
    setClock(T0.plusSeconds(30));
    sender.sendPending();

    assertThat(sends).hasValue(7);
    for (long outboxId : outboxIds.subList(0, 5)) {
      assertThat(status(outboxId)).isEqualTo("PENDING");
      assertThat(attemptCount(outboxId)).isEqualTo(2);
    }
    for (long outboxId : outboxIds.subList(5, 7)) {
      assertThat(status(outboxId)).isEqualTo("SENT");
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("resettingOutcomeCases")
  @DisplayName("[NOT-04] 성공이나 GONE이나 400 결과를 받은 재시도 행은 연속 실패 횟수를 0으로 되돌린다")
  void successfulOrGoneRowResetsConsecutiveFailureCount(
      String name, PushResult resetResult, String resetStatus) {
    List<Long> outboxIds = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      long memberId = insertMember("reset-" + name + "-" + i, "ACTIVE");
      insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/reset-" + name + "-" + i);
      long notificationId = insertNotification(memberId, "재설정 " + i);
      outboxIds.add(insertRetryOutbox(notificationId, memberId));
    }
    AtomicInteger calls = new AtomicInteger();

    sender(
            (target, message) -> {
              int call = calls.incrementAndGet();
              return call == 5 || call == 10 ? resetResult : PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(calls).hasValue(10);
    for (int i : List.of(4, 9)) {
      assertThat(status(outboxIds.get(i))).isEqualTo(resetStatus);
    }
    for (int i = 0; i < 10; i++) {
      if (i == 4 || i == 9) {
        continue;
      }
      assertThat(status(outboxIds.get(i))).isEqualTo("PENDING");
      assertThat(attemptCount(outboxIds.get(i))).isEqualTo(2);
    }
  }

  static Stream<Arguments> resettingOutcomeCases() {
    return Stream.of(
        Arguments.of("SENT", PushResult.sent(), "SENT"),
        Arguments.of("GONE", PushResult.gone(), "SKIPPED"),
        Arguments.of("REJECTED", PushResult.rejected("HTTP 400"), "FAILED"));
  }

  @Test
  @DisplayName("[NOT-04] 구독이 없어 SKIPPED된 행은 연속 실패 횟수를 되돌리지 않는다")
  void skippedRowDoesNotResetConsecutiveFailureCount() {
    List<Long> retryOutboxIds = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      long memberId = insertMember("skip-retry-" + i, "ACTIVE");
      insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/skip-retry-" + i);
      long notificationId = insertNotification(memberId, "재시도 " + i);
      retryOutboxIds.add(insertRetryOutbox(notificationId, memberId));
    }
    long skippedMember = insertMember("skip-no-sub", "ACTIVE");
    long skippedOutbox = insertRetryOutbox(insertNotification(skippedMember, "건너뜀"), skippedMember);
    List<Long> afterOutboxIds = new ArrayList<>();
    for (int i = 0; i < 2; i++) {
      long memberId = insertMember("skip-after-" + i, "ACTIVE");
      insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/skip-after-" + i);
      long notificationId = insertNotification(memberId, "이후 재시도 " + i);
      afterOutboxIds.add(insertRetryOutbox(notificationId, memberId));
    }
    AtomicInteger sends = new AtomicInteger();

    sender(
            (target, message) -> {
              sends.incrementAndGet();
              return PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(retryOutboxIds).allSatisfy(id -> assertThat(attemptCount(id)).isEqualTo(2));
    assertThat(sends).hasValue(5);
    assertThat(status(skippedOutbox)).isEqualTo("SKIPPED");
    assertThat(status(afterOutboxIds.get(0))).isEqualTo("PENDING");
    assertThat(attemptCount(afterOutboxIds.get(0))).isEqualTo(2);
    assertThat(status(afterOutboxIds.get(1))).isEqualTo("PENDING");
    assertThat(attemptCount(afterOutboxIds.get(1))).isEqualTo(1);
    assertThat(nextAttemptAt(afterOutboxIds.get(1))).isEqualTo(T0);
  }

  @Test
  @DisplayName("[NOT-04] 구독 하나는 SENT 하나는 RETRY인 행이 6건 이어져도 주기를 멈추지 않는다")
  void partiallySuccessfulRowsDoNotCountAsConsecutiveFailures() {
    long memberId = insertMember("partial-six", "ACTIVE");
    String sentEndpoint = "https://fcm.googleapis.com/fcm/send/partial-six-sent";
    String retryEndpoint = "https://fcm.googleapis.com/fcm/send/partial-six-retry";
    insertSubscription(memberId, sentEndpoint);
    insertSubscription(memberId, retryEndpoint);
    List<Long> outboxIds = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      long notificationId = insertNotification(memberId, "부분 성공 " + i);
      outboxIds.add(insertRetryOutbox(notificationId, memberId));
    }
    AtomicInteger sends = new AtomicInteger();

    sender(
            (target, message) -> {
              sends.incrementAndGet();
              return target.endpoint().equals(sentEndpoint)
                  ? PushResult.sent()
                  : PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(sends).hasValue(12);
    assertThat(outboxIds)
        .allSatisfy(id -> {
          assertThat(status(id)).isEqualTo("PENDING");
          assertThat(attemptCount(id)).isEqualTo(2);
        });
  }

  @Test
  @DisplayName("[NOT-04] 재시도가 연속 실패로 멈춘 다음 주기는 재시도 1건만 확인하고 성공하면 남은 재시도 행을 모두 보낸다")
  void probesOneRowAfterStopAndResumesOnSuccess() {
    long memberId = insertMember("limit-probe", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/limit-probe");
    for (int i = 0; i < 12; i++) {
      insertRetryOutbox(insertNotification(memberId, "확인 " + i), memberId);
    }
    AtomicBoolean succeed = new AtomicBoolean(false);
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          return succeed.get() ? PushResult.sent() : PushResult.retry("HTTP 503");
        });

    sender.sendPending();
    assertThat(sends).hasValue(5);

    setClock(T0.plusSeconds(30));
    sender.sendPending();
    assertThat(sends).hasValue(6);

    succeed.set(true);
    setClock(T0.plusMinutes(5));
    sender.sendPending();
    assertThat(sends).hasValue(17);
  }

  @Test
  @DisplayName("[NOT-04] 연속 실패로 멈춘 다음 주기에 건너뛴 행이 먼저 나와도 그 뒤의 행을 보낸다")
  void skippedRowDoesNotStopCycleAfterConsecutiveFailureStop() {
    long failingMember = insertMember("stop-then-skip", "ACTIVE");
    insertSubscription(failingMember, "https://fcm.googleapis.com/fcm/send/stop-then-skip");
    for (int i = 0; i < 5; i++) {
      insertRetryOutbox(insertNotification(failingMember, "실패 " + i), failingMember);
    }
    long skippedMember = insertMember("stop-then-no-sub", "ACTIVE");
    long skippedOutbox = insertRetryOutbox(insertNotification(skippedMember, "건너뜀"), skippedMember);
    long nextMember = insertMember("stop-then-sent", "ACTIVE");
    insertSubscription(nextMember, "https://fcm.googleapis.com/fcm/send/after-skip");
    long nextOutbox = insertRetryOutbox(insertNotification(nextMember, "다음"), nextMember);
    PushOutboxSender sender =
        sender((target, message) ->
            target.endpoint().endsWith("after-skip")
                ? PushResult.sent()
                : PushResult.retry("HTTP 503"));

    sender.sendPending();
    assertThat(status(skippedOutbox)).isEqualTo("PENDING");

    setClock(T0.plusSeconds(30));
    sender.sendPending();

    assertThat(status(skippedOutbox)).isEqualTo("SKIPPED");
    assertThat(status(nextOutbox)).isEqualTo("SENT");
  }

  @Test
  @DisplayName("[NOT-04] 5건이 안 되게 실패하고 끝난 주기의 횟수는 다음 주기로 이어진다")
  void carriesConsecutiveFailuresToNextCycle() {
    long memberId = insertMember("limit-carry", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/limit-carry");
    for (int i = 0; i < 3; i++) {
      insertRetryOutbox(insertNotification(memberId, "이어서 " + i), memberId);
    }
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          return PushResult.retry("HTTP 503");
        });

    sender.sendPending();
    assertThat(sends).hasValue(3);

    setClock(T0.plusMinutes(5));
    sender.sendPending();
    assertThat(sends).hasValue(5);
  }

  @Test
  @DisplayName("[NOT-04] 4건이 연속 실패한 뒤 구독 하나만 성공한 행이 나오면 횟수를 0으로 되돌린다")
  void partiallySuccessfulRowResetsConsecutiveFailureCount() {
    long memberId = insertMember("partial-reset", "ACTIVE");
    String recoveringEndpoint = "https://fcm.googleapis.com/fcm/send/partial-reset-a";
    insertSubscription(memberId, recoveringEndpoint);
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/partial-reset-b");
    List<String> tags = new ArrayList<>();
    for (int i = 0; i < 9; i++) {
      long notificationId = insertNotification(memberId, "부분 재설정 " + i);
      insertRetryOutbox(notificationId, memberId);
      tags.add("notification-" + notificationId);
    }
    AtomicInteger sends = new AtomicInteger();

    sender(
            (target, message) -> {
              sends.incrementAndGet();
              boolean partialRow = message.tag().equals(tags.get(4));
              return partialRow && target.endpoint().equals(recoveringEndpoint)
                  ? PushResult.sent()
                  : PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(sends).hasValue(18);
  }

  @Test
  @DisplayName("[NOT-04] 구독이 5개인 회원의 행 하나가 모두 RETRY여도 연속 실패는 1건으로 세고 다음 회원의 행을 보낸다")
  void countsRowsNotSubscriptionsForConsecutiveFailures() {
    long failingMember = insertMember("max-subs", "ACTIVE");
    for (int i = 0; i < 5; i++) {
      insertSubscription(failingMember, "https://fcm.googleapis.com/fcm/send/max-subs-" + i);
    }
    long failingOutbox =
        insertRetryOutbox(insertNotification(failingMember, "다섯 구독 실패"), failingMember);
    long nextMember = insertMember("after-max-subs", "ACTIVE");
    insertSubscription(nextMember, "https://fcm.googleapis.com/fcm/send/next-row");
    long nextOutbox = insertRetryOutbox(insertNotification(nextMember, "다음 회원"), nextMember);
    AtomicInteger sends = new AtomicInteger();

    sender(
            (target, message) -> {
              sends.incrementAndGet();
              return target.endpoint().contains("max-subs")
                  ? PushResult.retry("HTTP 503")
                  : PushResult.sent();
            })
        .sendPending();

    assertThat(sends).hasValue(6);
    assertThat(status(failingOutbox)).isEqualTo("PENDING");
    assertThat(attemptCount(failingOutbox)).isEqualTo(2);
    assertThat(status(nextOutbox)).isEqualTo("SENT");
  }

  @Test
  @DisplayName("[NOT-04] 처음 보내는 알림은 앞의 7건이 일시 실패해도 멈추지 않고 뒤의 알림을 그 주기에 보낸다")
  void newRowsDoNotStopOnConsecutiveFailures() {
    long failingMember = insertMember("new-failing", "ACTIVE");
    insertSubscription(failingMember, "https://fcm.googleapis.com/fcm/send/new-failing");
    List<Long> failingIds = new ArrayList<>();
    for (int i = 0; i < 7; i++) {
      failingIds.add(
          insertOutbox(insertNotification(failingMember, "실패 " + i), failingMember, T0, T0));
    }
    long normalMember = insertMember("new-normal", "ACTIVE");
    insertSubscription(normalMember, "https://fcm.googleapis.com/fcm/send/new-normal");
    long normalOutbox = insertOutbox(insertNotification(normalMember, "정상"), normalMember, T0, T0);

    sender((target, message) ->
            target.endpoint().endsWith("new-normal")
                ? PushResult.sent()
                : PushResult.retry("HTTP 503"))
        .sendPending();

    assertThat(status(normalOutbox)).isEqualTo("SENT");
    assertThat(failingIds)
        .allSatisfy(id -> {
          assertThat(status(id)).isEqualTo("PENDING");
          assertThat(attemptCount(id)).isEqualTo(1);
        });
  }

  @Test
  @DisplayName("[NOT-04] 재시도가 연속 실패로 멈춘 다음 주기에도 처음 보내는 알림을 먼저 보내고, 그 알림이 성공하면 남은 재시도도 보낸다")
  void newRowsAreSentWhileRetriesAreHalted() {
    long failingMember = insertMember("halted-retry", "ACTIVE");
    insertSubscription(failingMember, "https://fcm.googleapis.com/fcm/send/halted-retry");
    List<Long> retryIds = new ArrayList<>();
    for (int i = 0; i < 7; i++) {
      retryIds.add(insertRetryOutbox(insertNotification(failingMember, "재시도 " + i), failingMember));
    }
    PushOutboxSender sender =
        sender((target, message) ->
            target.endpoint().endsWith("halted-normal")
                ? PushResult.sent()
                : PushResult.retry("HTTP 503"));
    sender.sendPending();
    long normalMember = insertMember("halted-normal", "ACTIVE");
    insertSubscription(normalMember, "https://fcm.googleapis.com/fcm/send/halted-normal");
    long normalOutbox =
        insertOutbox(
            insertNotification(normalMember, "정상"),
            normalMember,
            T0.plusSeconds(30),
            T0.plusSeconds(30));

    setClock(T0.plusSeconds(30));
    sender.sendPending();

    assertThat(status(normalOutbox)).isEqualTo("SENT");
    assertThat(retryIds.subList(5, 7)).allSatisfy(id -> assertThat(attemptCount(id)).isEqualTo(2));
  }

  @Test
  @DisplayName("[NOT-04] 처음 보내는 알림이 연속 5건 실패하면 그 주기의 재시도 알림은 보내지 않는다")
  void newRowFailuresHaltRetriesInSameCycle() {
    long memberId = insertMember("new-halts-retry", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/new-halts-retry");
    long retryOutbox = insertRetryOutbox(insertNotification(memberId, "재시도"), memberId);
    for (int i = 0; i < 5; i++) {
      insertOutbox(insertNotification(memberId, "새 알림 " + i), memberId, T0, T0);
    }
    AtomicInteger sends = new AtomicInteger();

    sender(
            (target, message) -> {
              sends.incrementAndGet();
              return PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(sends).hasValue(5);
    assertThat(attemptCount(retryOutbox)).isEqualTo(1);
    assertThat(nextAttemptAt(retryOutbox)).isEqualTo(T0);
  }

  @Test
  @DisplayName("[NOT-04] 구독이 400이면 다시 보내지 않고 바로 FAILED이며 오류는 HTTP 400이다")
  void rejectedSubscriptionFailsRowWithoutRetry() {
    long memberId = insertMember("rejected", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/rejected");
    long outboxId = insertOutbox(insertNotification(memberId, "거절"), memberId, T0, T0);
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          return PushResult.rejected("HTTP 400");
        });

    sender.sendPending();
    setClock(T0.plusMinutes(1));
    sender.sendPending();

    assertThat(sends).hasValue(1);
    assertThat(status(outboxId)).isEqualTo("FAILED");
    assertThat(attemptCount(outboxId)).isEqualTo(1);
    assertThat(lastError(outboxId)).isEqualTo("HTTP 400");
    assertThat(endpoints(memberId)).containsExactly("https://fcm.googleapis.com/fcm/send/rejected");
  }

  @Test
  @DisplayName("[NOT-04] 400의 오류 글이 100자를 넘으면 100자까지만 남기고 FAILED로 쓴다")
  void truncatesRejectedErrorTo100Characters() {
    long memberId = insertMember("rejected-long", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/rejected-long");
    long outboxId = insertOutbox(insertNotification(memberId, "긴 거절"), memberId, T0, T0);

    sender((target, message) -> PushResult.rejected("R".repeat(150))).sendPending();

    assertThat(status(outboxId)).isEqualTo("FAILED");
    assertThat(lastError(outboxId)).isEqualTo("R".repeat(100));
  }

  @Test
  @DisplayName("[NOT-04] 처음 보내는 알림이 5건 실패한 뒤 성공하면 그 주기의 재시도 알림도 보낸다")
  void retriesResumeWhenNewRowSucceedsAfterFiveFailures() {
    long memberId = insertMember("new-recovers", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/new-recovers");
    long retryOutbox = insertRetryOutbox(insertNotification(memberId, "재시도"), memberId);
    List<String> failingTags = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      long notificationId = insertNotification(memberId, "실패 " + i);
      insertOutbox(notificationId, memberId, T0, T0);
      failingTags.add("notification-" + notificationId);
    }
    insertOutbox(insertNotification(memberId, "성공"), memberId, T0, T0);

    sender((target, message) ->
            failingTags.contains(message.tag()) ? PushResult.retry("HTTP 503") : PushResult.sent())
        .sendPending();

    assertThat(status(retryOutbox)).isEqualTo("SENT");
    assertThat(attemptCount(retryOutbox)).isEqualTo(2);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rejectedWithOtherCases")
  @DisplayName("[NOT-04] 400인 구독이 있어도 다른 구독이 성공하면 SENT이고 일시 실패하면 다시 시도한다")
  void rejectedSubscriptionFollowsOtherSubscriptionResult(
      String name, PushResult other, String expectedStatus, String expectedError) {
    long memberId = insertMember("rejected-with-" + name, "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/rejected-" + name);
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/other-" + name);
    long outboxId = insertOutbox(insertNotification(memberId, "섞인 결과"), memberId, T0, T0);

    sender((target, message) ->
            target.endpoint().contains("/rejected-") ? PushResult.rejected("HTTP 400") : other)
        .sendPending();

    assertThat(status(outboxId)).isEqualTo(expectedStatus);
    assertThat(lastError(outboxId)).isEqualTo(expectedError);
  }

  static Stream<Arguments> rejectedWithOtherCases() {
    return Stream.of(
        Arguments.of("sent", PushResult.sent(), "SENT", null),
        Arguments.of("retry", PushResult.retry("HTTP 503"), "PENDING", "HTTP 503"));
  }

  @Test
  @Timeout(30)
  @DisplayName("[NOT-04] 결과 쓰기가 계속 예외를 내는 행이 첫 묶음 50건을 채워도 주기가 끝나고 51번째 행은 SENT다")
  void resultWriteFailureDoesNotRepeatRowsAndContinuesToNextBatch() {
    long memberId = insertMember("write-fails", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/write-fails");
    List<Long> outboxIds = new ArrayList<>();
    for (int i = 0; i < 51; i++) {
      long notificationId = insertNotification(memberId, "결과 쓰기 " + i);
      outboxIds.add(insertOutbox(notificationId, memberId, T0, T0));
    }
    long lastFailingId = outboxIds.get(49);
    long lastOutboxId = outboxIds.get(50);
    AtomicInteger sends = new AtomicInteger();
    String trigger = "trg_push_outbox_test_fail_sent";

    try {
      migrationJdbc()
          .execute(
              "CREATE TRIGGER "
                  + trigger
                  + " BEFORE UPDATE ON notification_outbox FOR EACH ROW"
                  + " BEGIN IF NEW.status = 'SENT' AND NEW.id <= "
                  + lastFailingId
                  + " THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'result write failed';"
                  + " END IF; END");

      sender(
              (target, message) -> {
                sends.incrementAndGet();
                return PushResult.sent();
              })
          .sendPending();

      assertThat(sends).hasValue(51);
      for (long failingId : outboxIds.subList(0, 50)) {
        assertThat(status(failingId)).isEqualTo("PENDING");
        assertThat(attemptCount(failingId)).isEqualTo(1);
      }
      assertThat(status(lastOutboxId)).isEqualTo("SENT");
    } finally {
      migrationJdbc().execute("DROP TRIGGER IF EXISTS " + trigger);
    }
  }

  @Test
  @Timeout(30)
  @DisplayName("[NOT-04] 50번째 행에서 인터럽트되면 51번째 행은 보내지 않고 PENDING이며 주기가 끝난다")
  void stopsAtInterruptOnFiftiethRowAndLeavesNextRowPending() {
    long memberId = insertMember("interrupt-50th", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/interrupt-50th");
    List<Long> outboxIds = new ArrayList<>();
    for (int i = 0; i < 51; i++) {
      long notificationId = insertNotification(memberId, "중단 " + i);
      outboxIds.add(insertOutbox(notificationId, memberId, T0, T0));
    }
    AtomicInteger sends = new AtomicInteger();

    try {
      sender(
              (target, message) -> {
                if (sends.incrementAndGet() == 50) {
                  Thread.currentThread().interrupt();
                }
                return PushResult.sent();
              })
          .sendPending();
      Thread.interrupted();

      assertThat(sends).hasValue(50);
      assertThat(status(outboxIds.get(50))).isEqualTo("PENDING");
      assertThat(attemptCount(outboxIds.get(50))).isZero();
      assertThat(sentAt(outboxIds.get(50))).isNull();
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  @DisplayName("[NOT-04] 주기 중에 보낼 차례가 된 행은 둘째 묶음 조회에서도 보내지 않고 PENDING으로 남는다")
  void doesNotSendRowThatBecomesDueDuringCycle() {
    long memberId = insertMember("becomes-due", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/becomes-due");
    List<Long> dueIds = new ArrayList<>();
    for (int i = 0; i < 50; i++) {
      long notificationId = insertNotification(memberId, "이미 차례 " + i);
      dueIds.add(insertOutbox(notificationId, memberId, T0, T0));
    }
    long laterNotificationId = insertNotification(memberId, "주기 중에 차례");
    long laterOutboxId = insertOutbox(laterNotificationId, memberId, T0.plusMinutes(1), T0);
    AtomicInteger sends = new AtomicInteger();

    sender(
            (target, message) -> {
              if (sends.incrementAndGet() == 1) {
                setClock(T0.plusMinutes(5));
              }
              return PushResult.sent();
            })
        .sendPending();

    assertThat(dueIds).allSatisfy(id -> assertThat(status(id)).isEqualTo("SENT"));
    assertThat(sends).hasValue(50);
    assertThat(status(laterOutboxId)).isEqualTo("PENDING");
    assertThat(sentAt(laterOutboxId)).isNull();
  }

  private PushOutboxSender sender(PushChannel channel) {
    PushProperties oneAtATime =
        new PushProperties(
            pushProperties.allowedHosts(),
            pushProperties.vapidPublicKey(),
            pushProperties.batchSendHour(),
            pushProperties.vapidPrivateKey(),
            pushProperties.vapidSubject(),
            pushProperties.retryMinutes(),
            1);
    return new PushOutboxSender(outboxMapper, subscriptionService, channel, oneAtATime, clock);
  }

  @Test
  @DisplayName(
      "[NOT-04] 발송 가능 시각에서 24시간이 된 행은 보내고, 24시간을 넘긴 행은 처음 보내는 행도 재시도 행도 보내지 않고 FAILED로 끝낸다")
  void doesNotSendRowsPastOneDay() {
    long memberId = insertMember("stale", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/stale");
    long onTime = insertOutbox(insertNotification(memberId, "24시간"), memberId, T0, T0);
    LocalDateTime late = T0.minusSeconds(1);
    long staleNew = insertOutbox(insertNotification(memberId, "때가 지남"), memberId, late, late);
    long staleRetry = insertRetryOutbox(insertNotification(memberId, "때가 지난 재시도"), memberId);
    jdbc.update("UPDATE notification_outbox SET send_after = ? WHERE id = ?", late, staleRetry);
    setClock(T0.plusDays(1));

    scheduledSender.sendPending();

    assertThat(recordingChannel.messages()).extracting(PushMessage::body).containsExactly("24시간");
    assertThat(status(onTime)).isEqualTo("SENT");
    assertThat(status(staleNew)).isEqualTo("FAILED");
    assertThat(lastError(staleNew)).isEqualTo("24시간이 지나 보내지 않음");
    assertThat(attemptCount(staleNew)).isZero();
    assertThat(status(staleRetry)).isEqualTo("FAILED");
    assertThat(lastError(staleRetry)).isEqualTo("24시간이 지나 보내지 않음");
    assertThat(attemptCount(staleRetry)).isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-04] 24시간을 넘긴 행도 받을 구독이 없으면 FAILED가 아니라 SKIPPED다")
  void staleRowWithoutSubscriptionIsSkipped() {
    long memberId = insertMember("stale-no-sub", "ACTIVE");
    long outboxId = insertOutbox(insertNotification(memberId, "구독 없음"), memberId, T0, T0);
    setClock(T0.plusDays(30));

    scheduledSender.sendPending();

    assertThat(status(outboxId)).isEqualTo("SKIPPED");
    assertThat(lastError(outboxId)).isNull();
  }

  @Test
  @DisplayName("[NOT-04] [NOT-05] 24시간이 지나 FAILED가 된 행을 관리자가 다시 보내면 발송 가능 시각이 새로 잡혀 보낸다")
  void sendsStaleRowAfterAdminRetry() {
    long memberId = insertMember("stale-admin", "ACTIVE");
    insertSubscription(memberId, "https://fcm.googleapis.com/fcm/send/stale-admin");
    long outboxId = insertOutbox(insertNotification(memberId, "다시 보낸 문구"), memberId, T0, T0);
    LocalDateTime later = T0.plusDays(20);
    setClock(later);
    scheduledSender.sendPending();
    assertThat(status(outboxId)).isEqualTo("FAILED");

    outboxAdminService.retry(outboxId);
    scheduledSender.sendPending();

    assertThat(recordingChannel.messages())
        .extracting(PushMessage::body)
        .containsExactly("다시 보낸 문구");
    assertThat(status(outboxId)).isEqualTo("SENT");
  }

  private void setClock(LocalDateTime kst) {
    doReturn(kst.atZone(ZONE).toInstant()).when(clock).instant();
  }

  private long insertMember(String name, String status) {
    return MemberFixture.insert(jdbc, encoder, "push-sender-" + name + "@farm.com", "USER", status);
  }

  private void insertSubscription(long memberId, String endpoint) {
    jdbc.update(
        "INSERT INTO push_subscription (member_id, endpoint, p256dh, auth, created_at, updated_at)"
            + " VALUES (?, ?, ?, ?, ?, ?)",
        memberId,
        endpoint,
        "p256dh",
        "auth",
        T0,
        T0);
  }

  private long insertNotification(long memberId, String message) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          PreparedStatement ps =
              con.prepareStatement(
                  "INSERT INTO notification (member_id, type, message, created_at)"
                      + " VALUES (?, ?, ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, memberId);
          ps.setString(2, "APPLICATION_ACCEPTED");
          ps.setString(3, message);
          ps.setObject(4, T0);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }

  private long insertOutbox(
      long notificationId, long memberId, LocalDateTime sendAfter, LocalDateTime nextAttemptAt) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          PreparedStatement ps =
              con.prepareStatement(
                  "INSERT INTO notification_outbox (notification_id, member_id, type, status,"
                      + " attempt_count, send_after, next_attempt_at, created_at)"
                      + " VALUES (?, ?, ?, 'PENDING', 0, ?, ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, notificationId);
          ps.setLong(2, memberId);
          ps.setString(3, "APPLICATION_ACCEPTED");
          ps.setObject(4, sendAfter);
          ps.setObject(5, nextAttemptAt);
          ps.setObject(6, T0);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }

  private long insertRetryOutbox(long notificationId, long memberId) {
    long outboxId = insertOutbox(notificationId, memberId, T0, T0);
    jdbc.update("UPDATE notification_outbox SET attempt_count = 1 WHERE id = ?", outboxId);
    return outboxId;
  }

  private String status(long outboxId) {
    return jdbc.queryForObject(
        "SELECT status FROM notification_outbox WHERE id = ?", String.class, outboxId);
  }

  private LocalDateTime sentAt(long outboxId) {
    return jdbc.queryForObject(
        "SELECT sent_at FROM notification_outbox WHERE id = ?", LocalDateTime.class, outboxId);
  }

  private LocalDateTime nextAttemptAt(long outboxId) {
    return jdbc.queryForObject(
        "SELECT next_attempt_at FROM notification_outbox WHERE id = ?",
        LocalDateTime.class,
        outboxId);
  }

  private int attemptCount(long outboxId) {
    return jdbc.queryForObject(
        "SELECT attempt_count FROM notification_outbox WHERE id = ?", Integer.class, outboxId);
  }

  private String lastError(long outboxId) {
    return jdbc.queryForObject(
        "SELECT last_error FROM notification_outbox WHERE id = ?", String.class, outboxId);
  }

  private List<String> endpoints(long memberId) {
    return jdbc.queryForList(
        "SELECT endpoint FROM push_subscription WHERE member_id = ? ORDER BY created_at, id",
        String.class,
        memberId);
  }

  private void cleanup() {
    jdbc.update(
        "DELETE FROM notification_outbox WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'push-sender-%@farm.com')");
    jdbc.update(
        "DELETE FROM notification WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'push-sender-%@farm.com')");
    jdbc.update(
        "DELETE FROM push_subscription WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'push-sender-%@farm.com')");
    jdbc.update(
        "DELETE FROM notification_setting WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'push-sender-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'push-sender-%@farm.com'");
  }
}
