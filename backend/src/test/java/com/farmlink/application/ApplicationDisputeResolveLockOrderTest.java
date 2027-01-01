package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.DisputeOwner;
import com.farmlink.application.domain.DisputeRow;
import com.farmlink.application.domain.DisputeStatus;
import com.farmlink.application.domain.WorkSchedule;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationDisputeResolveLockOrderTest {

  private static final long DISPUTE_ID = 21L;
  private static final long SCHEDULE_ID = 11L;
  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final long ADMIN_ID = 1L;
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final String COMMENT = "현장 기록을 확인했습니다.";

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final NotificationService notificationService = mock(NotificationService.class);
  private final ApplicationService service =
      new ApplicationService(
          mapper,
          jobService,
          memberService,
          mock(SettlementService.class),
          notificationService,
          mock(ApplicationBackfillService.class),
          new StaticListableBeanFactory(Map.of()).getBeanProvider(MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          TransactionOperations.withoutTransaction(),
          CLOCK);

  @Test
  @DisplayName("[APP-04] 이의 판정은 일반 SELECT, 공고, 회원, 지원, 근무, 이의 순으로 잠그고 근무와 이의의 판정 시각을 Clock으로 기록한다")
  void locksInOrderAndRecordsClockTime() {
    givenReceived(DisputeStatus.RECEIVED);

    service.resolveDispute(DISPUTE_ID, ADMIN_ID, true, COMMENT);

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(mapper).findDisputeOwner(DISPUTE_ID);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(List.of(POSTER_ID, WORKER_ID, ADMIN_ID));
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
    order.verify(mapper).findScheduleByIdForUpdate(SCHEDULE_ID);
    order.verify(mapper).findDisputeStatusForUpdate(DISPUTE_ID);
    order
        .verify(mapper)
        .markAttendance(
            SCHEDULE_ID, Attendance.DISPUTED, Attendance.ATTENDED, NOW, CheckedBy.ADMIN);
    order.verify(mapper).resolveDispute(DISPUTE_ID, DisputeStatus.ACCEPTED, ADMIN_ID, COMMENT, NOW);
    verify(notificationService)
        .notify(
            POSTER_ID,
            NotificationType.DISPUTE_RESULT_TO_POSTER,
            JOB_ID,
            APPLICATION_ID,
            "사과 수확 일손",
            Map.of("workDate", "4/1", "result", "인정했습니다"));
  }

  @Test
  @DisplayName("[APP-04] RECEIVED가 아닌 이의를 판정하면 409 INVALID_STATE이고 근무와 이의를 바꾸지 않는다")
  void notReceivedIsInvalidState() {
    givenReceived(DisputeStatus.DISMISSED);

    assertThatThrownBy(() -> service.resolveDispute(DISPUTE_ID, ADMIN_ID, false, COMMENT))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).markAttendance(any(), any(), any(), any(), any());
    verify(mapper, never()).resolveDispute(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] 이의 판정이 바꾼 근무가 없으면 예외를 던지고 이의를 바꾸지 않는다")
  void unchangedScheduleFails() {
    givenReceived(DisputeStatus.RECEIVED);
    when(mapper.markAttendance(any(), any(), any(), any(), any())).thenReturn(0);

    assertThatThrownBy(() -> service.resolveDispute(DISPUTE_ID, ADMIN_ID, true, COMMENT))
        .isInstanceOf(IllegalStateException.class);
    verify(mapper, never()).resolveDispute(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] 이의 판정이 바꾼 이의가 없으면 예외를 던져 되돌린다")
  void unchangedDisputeFails() {
    givenReceived(DisputeStatus.RECEIVED);
    when(mapper.resolveDispute(any(), any(), any(), any(), any())).thenReturn(0);

    assertThatThrownBy(() -> service.resolveDispute(DISPUTE_ID, ADMIN_ID, true, COMMENT))
        .isInstanceOf(IllegalStateException.class);
  }

  private void givenReceived(DisputeStatus status) {
    when(mapper.findDisputeOwner(DISPUTE_ID))
        .thenReturn(new DisputeOwner(SCHEDULE_ID, APPLICATION_ID, JOB_ID, POSTER_ID, WORKER_ID));
    JobPost post = mock(JobPost.class);
    when(post.getId()).thenReturn(JOB_ID);
    when(post.getTitle()).thenReturn("사과 수확 일손");
    when(post.getLastWorkDate()).thenReturn(TODAY.minusDays(3));
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(post);
    when(mapper.markAttendance(any(), any(), any(), any(), any())).thenReturn(1);
    when(mapper.resolveDispute(any(), any(), any(), any(), any())).thenReturn(1);
    when(mapper.findDisputeStatusForUpdate(DISPUTE_ID)).thenReturn(status);
    when(mapper.findSchedulesByApplication(APPLICATION_ID)).thenReturn(List.of(pendingSchedule()));
    when(mapper.findDisputeRow(DISPUTE_ID)).thenReturn(row());
  }

  private static WorkSchedule pendingSchedule() {
    return new WorkSchedule(
        12L,
        APPLICATION_ID,
        WORKER_ID,
        TODAY.plusDays(1),
        Attendance.PENDING,
        null,
        null,
        LocalTime.of(8, 0),
        null,
        null,
        "123456",
        0);
  }

  private static DisputeRow row() {
    return new DisputeRow(
        DISPUTE_ID,
        SCHEDULE_ID,
        APPLICATION_ID,
        TODAY,
        JOB_ID,
        "사과 수확 일손",
        LocalTime.of(8, 0),
        POSTER_ID,
        "구인자",
        WORKER_ID,
        "작업자",
        DisputeStatus.ACCEPTED,
        "출근했습니다.",
        NOW,
        null,
        NOW,
        ADMIN_ID,
        "관리자",
        COMMENT,
        NOW,
        NOW);
  }
}
