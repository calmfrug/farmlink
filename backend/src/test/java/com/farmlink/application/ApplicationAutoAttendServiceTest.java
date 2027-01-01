package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.AttendanceNoticeTarget;
import com.farmlink.application.domain.JobApplication;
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
import com.farmlink.notification.domain.NotificationDraft;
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
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationAutoAttendServiceTest {

  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final long SCHEDULE_ID = 11L;
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate LAST_WORK_DATE = LocalDate.of(2031, 3, 28);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private static final AttendanceNoticeTarget NOTICE_TARGET =
      new AttendanceNoticeTarget(APPLICATION_ID, JOB_ID, POSTER_ID, "사과 수확");

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final SettlementService settlementService = mock(SettlementService.class);
  private final NotificationService notificationService = mock(NotificationService.class);
  private final ApplicationService service =
      new ApplicationService(
          mapper,
          jobService,
          memberService,
          settlementService,
          notificationService,
          mock(ApplicationBackfillService.class),
          new StaticListableBeanFactory(Map.of()).getBeanProvider(MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          TransactionOperations.withoutTransaction(),
          CLOCK);

  @Test
  @DisplayName(
      "[BAT-01] 잠근 뒤 다시 읽은 지원이 ACCEPTED가 아니면 autoAttend는 BusinessException을 던지고 근무를 바꾸지 않는다")
  void notAcceptedThrowsAndKeepsSchedules() {
    given(ApplicationStatus.COMPLETED, LAST_WORK_DATE);

    assertThatThrownBy(() -> service.autoAttend(List.of(APPLICATION_ID), TARGET))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).findPendingScheduleIdsByApplications(any());
    verify(mapper, never()).attendLocked(any(), any());
    verify(mapper, never()).finishLocked(any(), any(), any());
    verify(settlementService, never()).createForAll(any());
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 자동 출근은 일반 SELECT, 공고, 회원, 지원, 근무 순으로 잠그고 PENDING 근무를 Clock 시각의 ATTENDED(SYSTEM)로 바꾼 뒤 COMPLETED로 끝내고 정산을 한 번 만든다")
  void locksInOrderThenCompletes() {
    given(ApplicationStatus.ACCEPTED, LAST_WORK_DATE);
    when(mapper.findPendingScheduleIdsByApplications(Set.of(APPLICATION_ID)))
        .thenReturn(List.of(SCHEDULE_ID));
    when(mapper.lockPendingSchedulesForUpdate(List.of(SCHEDULE_ID)))
        .thenReturn(List.of(SCHEDULE_ID));
    when(mapper.findSchedulesByApplications(Set.of(APPLICATION_ID)))
        .thenReturn(List.of(schedule(Attendance.ATTENDED)));
    when(mapper.attendLocked(List.of(SCHEDULE_ID), NOW)).thenReturn(1);
    when(mapper.finishLocked(List.of(APPLICATION_ID), ApplicationStatus.COMPLETED, NOW))
        .thenReturn(1);

    service.autoAttend(List.of(APPLICATION_ID), TARGET);

    InOrder order = inOrder(jobService, memberService, mapper, settlementService);
    order.verify(mapper).findByIds(Set.of(APPLICATION_ID));
    order.verify(jobService).lockAllForUpdate(Set.of(JOB_ID));
    order.verify(memberService).lockForShare(Set.of(WORKER_ID, POSTER_ID));
    order.verify(mapper).findByIdsForUpdate(Set.of(APPLICATION_ID));
    order.verify(mapper).findPendingScheduleIdsByApplications(Set.of(APPLICATION_ID));
    order.verify(mapper).lockPendingSchedulesForUpdate(List.of(SCHEDULE_ID));
    order.verify(mapper).attendLocked(List.of(SCHEDULE_ID), NOW);
    order.verify(mapper).findSchedulesByApplications(Set.of(APPLICATION_ID));
    order.verify(mapper).finishLocked(List.of(APPLICATION_ID), ApplicationStatus.COMPLETED, NOW);
    order.verify(settlementService).createForAll(List.of(APPLICATION_ID));
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-01) 잠근 공고의 마지막 작업일 + 3일이 targetDate보다 뒤면 autoAttend는 BusinessException을 던지고 근무를 바꾸지 않는다")
  void notYetDueThrowsAndKeepsSchedules() {
    given(ApplicationStatus.ACCEPTED, TARGET.minusDays(2));

    assertThatThrownBy(() -> service.autoAttend(List.of(APPLICATION_ID), TARGET))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).findPendingScheduleIdsByApplications(any());
    verify(mapper, never()).attendLocked(any(), any());
    verify(mapper, never()).finishLocked(any(), any(), any());
    verify(settlementService, never()).createForAll(any());
  }

  @Test
  @DisplayName("[BAT-01] 일반 SELECT로 읽은 지원 id 중 없는 id가 있으면 autoAttend는 NOT_FOUND를 던지고 잠그지 않는다")
  void missingApplicationIdIsNotFound() {
    when(mapper.findByIds(Set.of(APPLICATION_ID))).thenReturn(List.of());

    assertThatThrownBy(() -> service.autoAttend(List.of(APPLICATION_ID), TARGET))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));

    verify(jobService, never()).lockAllForUpdate(any());
    verify(memberService, never()).lockForShare(any());
    verify(mapper, never()).findByIdsForUpdate(any());
  }

  @Test
  @DisplayName("[NOT-02] 자동 출근 예고는 기준일이 Clock의 어제면 마지막 작업일이 기준일 이틀 전인 지원의 구인자에게 만든다")
  void noticesWhenTargetDateIsYesterday() {
    when(mapper.findAttendanceNoticeTargets(LocalDate.of(2031, 3, 29)))
        .thenReturn(List.of(NOTICE_TARGET));

    assertThat(service.noticeAutoAttendance(LocalDate.of(2031, 3, 31))).isEqualTo(1);

    verify(notificationService)
        .notifyEach(
            NotificationType.AUTO_ATTENDANCE_SOON,
            List.of(
                new NotificationDraft(
                    POSTER_ID, JOB_ID, APPLICATION_ID, "사과 수확", "AUTO_ATTENDANCE_SOON:3")));
  }

  @Test
  @DisplayName("[NOT-02] 자동 출근 예고는 기준일이 Clock의 어제보다 앞이면 만들지 않는다")
  void skipsNoticeWhenTargetDateIsBeforeYesterday() {
    when(mapper.findAttendanceNoticeTargets(any())).thenReturn(List.of(NOTICE_TARGET));

    assertThat(service.noticeAutoAttendance(LocalDate.of(2031, 3, 30))).isZero();

    verify(notificationService, never()).notifyEach(any(), any());
  }

  private void given(ApplicationStatus status, LocalDate lastWorkDate) {
    when(mapper.findByIds(Set.of(APPLICATION_ID)))
        .thenReturn(List.of(application(ApplicationStatus.ACCEPTED)));
    JobPost job = mock(JobPost.class);
    when(job.getId()).thenReturn(JOB_ID);
    when(job.getPosterId()).thenReturn(POSTER_ID);
    when(job.getLastWorkDate()).thenReturn(lastWorkDate);
    when(jobService.lockAllForUpdate(Set.of(JOB_ID))).thenReturn(List.of(job));
    when(mapper.findByIdsForUpdate(Set.of(APPLICATION_ID)))
        .thenReturn(List.of(application(status)));
  }

  private static JobApplication application(ApplicationStatus status) {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "jobPostId", JOB_ID);
    ReflectionTestUtils.setField(application, "applicantId", WORKER_ID);
    ReflectionTestUtils.setField(application, "status", status);
    return application;
  }

  private static WorkSchedule schedule(Attendance attendance) {
    return new WorkSchedule(
        SCHEDULE_ID,
        APPLICATION_ID,
        WORKER_ID,
        LAST_WORK_DATE,
        attendance,
        NOW,
        null,
        LocalTime.of(8, 0),
        null,
        null,
        "123456",
        0);
  }
}
