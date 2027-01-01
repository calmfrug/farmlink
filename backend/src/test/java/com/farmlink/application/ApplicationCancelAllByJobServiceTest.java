package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationDateRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.CheckinType;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.PendingSchedule;
import com.farmlink.application.domain.WorkSchedule;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.application.service.JobCanceledListener;
import com.farmlink.job.domain.JobCanceledEvent;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationCancelAllByJobServiceTest {

  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final String REASON = "비가 와서 취소합니다.";
  private static final List<LocalDate> DATES =
      List.of(LocalDate.of(2031, 4, 3), LocalDate.of(2031, 4, 4));
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final NotificationService notificationService = mock(NotificationService.class);
  private final SettlementService settlementService = mock(SettlementService.class);
  private final ApplicationService service =
      new ApplicationService(
          mapper,
          jobService,
          memberService,
          settlementService,
          notificationService,
          mock(ApplicationBackfillService.class),
          new StaticListableBeanFactory(Map.of())
              .getBeanProvider(com.farmlink.common.block.MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          TransactionOperations.withoutTransaction(),
          CLOCK);

  @BeforeEach
  void stubLockedWrites() {
    when(mapper.cancelLocked(any(), any(), any(), any())).thenAnswer(this::sizeOfIds);
    when(mapper.cancelAcceptedLocked(any(), any(), any(), any())).thenAnswer(this::sizeOfIds);
    when(mapper.attendLocked(any(), any())).thenAnswer(this::sizeOfIds);
    when(mapper.deletePendingByIds(any())).thenAnswer(this::sizeOfIds);
  }

  @Test
  @DisplayName("[JOB-05] 정원이 찬 공고를 취소해도 재오픈하지 않는다: 공고가 CANCELED로 읽혀 accepted_count만 줄인다")
  void doesNotReopen() {
    JobPost canceled = job(JobStatus.CANCELED);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(canceled);
    stubActive(List.of(application(11, 21, ApplicationStatus.ACCEPTED)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    verify(jobService).decreaseAcceptedByDate(canceled, countsOf(1), TODAY);
    verify(mapper).cancelAcceptedLocked(List.of(11L), CanceledBy.POSTER, NOW, REASON);
  }

  @Test
  @DisplayName(
      "[JOB-05] 잠금 순서: job FOR UPDATE, member FOR SHARE(한 번에 id 오름차순), 지원 FOR UPDATE, PENDING 근무 FOR UPDATE, 근무 처리")
  void locksInOrder() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN));
    List<JobApplication> active =
        List.of(
            application(11, 30, ApplicationStatus.APPLIED),
            application(12, 21, ApplicationStatus.ACCEPTED));
    stubActive(active);
    stubPending(
        List.of(12L),
        new PendingSchedule(101L, TODAY.minusDays(1), CheckinType.SELF),
        new PendingSchedule(102L, TODAY, CheckinType.CODE),
        new PendingSchedule(103L, TODAY, CheckinType.SELF),
        new PendingSchedule(104L, TODAY.plusDays(1), CheckinType.CODE));

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    InOrder order = inOrder(jobService, memberService, mapper, settlementService);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(java.util.Set.of(POSTER_ID, 21L));
    order.verify(mapper).findActiveByJobForUpdate(JOB_ID);
    order.verify(mapper).cancelLocked(List.of(11L), CanceledBy.POSTER, NOW, REASON);
    order.verify(mapper).findPendingSchedulesForUpdate(List.of(101L, 102L, 103L, 104L));
    order.verify(mapper).attendLocked(List.of(101L, 102L), NOW);
    order.verify(mapper).deletePendingByIds(List.of(103L, 104L));
    order.verify(mapper).cancelAcceptedLocked(List.of(12L), CanceledBy.POSTER, NOW, REASON);
    order.verify(settlementService).createForAll(List.of(12L));
    verify(jobService, times(1)).lockForUpdate(JOB_ID);
    verify(memberService, times(1)).lockForShare(any());
    verify(mapper, times(1)).findActiveByJobForUpdate(JOB_ID);
    verify(mapper, times(1)).findPendingSchedulesForUpdate(any());
  }

  @Test
  @DisplayName("[JOB-05] 자정 1초 전 취소: 리스너는 Clock을 다시 읽지 않고 이벤트 시각으로 canceled_at과 E-16 오늘을 정한다")
  void usesEventTimeAcrossMidnight() {
    LocalDateTime beforeMidnight = LocalDateTime.of(2031, 4, 1, 23, 59, 59);
    Clock passedMidnight =
        Clock.fixed(Instant.parse("2031-04-01T15:00:01Z"), ZoneId.of("Asia/Seoul"));
    ApplicationService lateService =
        new ApplicationService(
            mapper,
            jobService,
            memberService,
            mock(SettlementService.class),
            mock(NotificationService.class),
            mock(ApplicationBackfillService.class),
            new StaticListableBeanFactory(Map.of())
                .getBeanProvider(com.farmlink.common.block.MemberBlockPolicy.class),
            new ApplicationItemConverter(),
            TransactionOperations.withoutTransaction(),
            passedMidnight);
    JobPost job = job(JobStatus.CANCELED);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job);
    stubActive(
        List.of(
            application(11, 30, ApplicationStatus.APPLIED),
            application(12, 21, ApplicationStatus.ACCEPTED)));
    stubPending(
        List.of(12L),
        new PendingSchedule(101L, TODAY.minusDays(1), CheckinType.SELF),
        new PendingSchedule(102L, TODAY, CheckinType.SELF));

    new JobCanceledListener(lateService)
        .onJobCanceled(new JobCanceledEvent(JOB_ID, beforeMidnight, REASON, false));

    verify(mapper).cancelLocked(List.of(11L), CanceledBy.POSTER, beforeMidnight, REASON);
    verify(mapper).cancelAcceptedLocked(List.of(12L), CanceledBy.POSTER, beforeMidnight, REASON);
    verify(mapper).attendLocked(List.of(101L), beforeMidnight);
    verify(mapper).deletePendingByIds(List.of(102L));
    verify(jobService).decreaseAcceptedByDate(job, countsOf(1), TODAY);
  }

  @Test
  @DisplayName("[JOB-05] APPLIED 지원은 근무와 accepted_count를 건드리지 않고 CANCELED(POSTER)로 바꾼다")
  void appliedOnlyChangesApplication() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN));
    stubActive(List.of(application(11, 30, ApplicationStatus.APPLIED)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    verify(mapper).cancelLocked(List.of(11L), CanceledBy.POSTER, NOW, REASON);
    verify(mapper, never()).cancelAcceptedLocked(any(), any(), any(), any());
    verify(mapper, never()).attendLocked(any(), any());
    verify(mapper, never()).deletePendingByIds(any());
    verify(jobService, never()).decreaseAcceptedByDate(any(), anyMap(), any());
  }

  @Test
  @DisplayName(
      "[JOB-05] APPLIED 여러 건과 ACCEPTED가 섞이면 APPLIED는 한 문장으로 한 번, ACCEPTED도 한 문장으로 한 번 취소하고 알림 작업자 목록은 지원 id 순서다")
  void cancelsAppliedAndAcceptedInOneStatementEach() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN));
    stubActive(
        List.of(
            application(11, 31, ApplicationStatus.APPLIED),
            application(12, 22, ApplicationStatus.ACCEPTED),
            application(13, 32, ApplicationStatus.APPLIED),
            application(14, 21, ApplicationStatus.ACCEPTED)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    verify(mapper, times(1)).cancelLocked(List.of(11L, 13L), CanceledBy.POSTER, NOW, REASON);
    verify(mapper, times(1))
        .cancelAcceptedLocked(List.of(12L, 14L), CanceledBy.POSTER, NOW, REASON);
    verify(mapper, never()).cancel(any(), any(), any(), any(), any());
    verify(jobService, times(1)).decreaseAcceptedByDate(any(), eq(countsOf(2)), eq(TODAY));
    verify(settlementService, times(1)).createForAll(List.of(12L, 14L));
    verify(notificationService)
        .notifyAll(List.of(31L, 22L, 32L, 21L), NotificationType.JOB_CANCELED, JOB_ID, null);
    InOrder order = inOrder(mapper);
    order.verify(mapper).findActiveByJobForUpdate(JOB_ID);
    order.verify(mapper).cancelLocked(List.of(11L, 13L), CanceledBy.POSTER, NOW, REASON);
    order.verify(mapper).cancelAcceptedLocked(List.of(12L, 14L), CanceledBy.POSTER, NOW, REASON);
  }

  @Test
  @DisplayName("[JOB-05] 잠근 근무보다 적게 지워지면 예외를 던지고 지원을 취소하지 않는다")
  void failsWhenFewerSchedulesAreDeleted() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN));
    stubActive(List.of(application(12, 21, ApplicationStatus.ACCEPTED)));
    stubPending(
        List.of(12L),
        new PendingSchedule(101L, TODAY.plusDays(1), CheckinType.SELF),
        new PendingSchedule(102L, TODAY.plusDays(2), CheckinType.SELF));
    when(mapper.deletePendingByIds(List.of(101L, 102L))).thenReturn(1);

    assertThatThrownBy(() -> service.cancelAllByJob(JOB_ID, NOW, REASON, false))
        .isInstanceOf(IllegalStateException.class);

    verify(mapper, never()).cancelAcceptedLocked(any(), any(), any(), any());
  }

  @Test
  @DisplayName("[JOB-05] 취소할 APPLIED 지원이 없으면 APPLIED 일괄 취소 문을 부르지 않는다")
  void doesNotCallCancelLockedWithoutApplied() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN));
    stubActive(List.of(application(12, 21, ApplicationStatus.ACCEPTED)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    verify(mapper, never()).cancelLocked(any(), any(), any(), any());
    verify(mapper).cancelAcceptedLocked(List.of(12L), CanceledBy.POSTER, NOW, REASON);
  }

  @Test
  @DisplayName(
      "[JOB-04] (E-21) 내리기 이벤트면 DISPUTED 근무나 이의 가능 근무가 있는 ACCEPTED 지원은 근무를 잠그지 않고 그대로 두며, 나머지 지원만 취소하고 그 작업자에게만 지원 id 순서로 알린다")
  void hideKeepsDisputedApplications() {
    JobPost job = job(JobStatus.HIDDEN);
    ReflectionTestUtils.setField(job, "lastWorkDate", TODAY);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job);
    stubActive(
        List.of(
            application(11, 31, ApplicationStatus.APPLIED),
            application(12, 22, ApplicationStatus.ACCEPTED),
            application(13, 23, ApplicationStatus.ACCEPTED),
            application(14, 24, ApplicationStatus.ACCEPTED)));
    when(mapper.findSchedulesByApplications(List.of(12L, 13L, 14L)))
        .thenReturn(
            List.of(
                schedule(12, Attendance.NO_SHOW, CheckedBy.POSTER),
                schedule(13, Attendance.DISPUTED, CheckedBy.POSTER),
                schedule(14, Attendance.ATTENDED, CheckedBy.POSTER)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, true);

    verify(mapper).cancelLocked(List.of(11L), CanceledBy.POSTER, NOW, REASON);
    verify(mapper).cancelAcceptedLocked(List.of(14L), CanceledBy.POSTER, NOW, REASON);
    verify(mapper, times(1)).cancelAcceptedLocked(any(), any(), any(), any());
    verify(mapper).findPendingScheduleIdsByApplications(List.of(14L));
    verify(settlementService).createForAll(List.of(14L));
    verify(notificationService)
        .notifyAll(List.of(31L, 24L), NotificationType.JOB_CANCELED, JOB_ID, null);
  }

  private void stubActive(List<JobApplication> active) {
    when(mapper.findDatesByApplications(any()))
        .thenAnswer(invocation ->
            invocation.<Collection<Long>>getArgument(0).stream()
                .flatMap(id -> DATES.stream().map(date -> new ApplicationDateRow(id, date)))
                .toList());
    when(mapper.findActiveByJob(JOB_ID)).thenReturn(active);
    when(mapper.findActiveByJobForUpdate(JOB_ID)).thenReturn(active);
  }

  private void stubPending(List<Long> applicationIds, PendingSchedule... schedules) {
    List<Long> ids = Arrays.stream(schedules).map(PendingSchedule::id).toList();
    when(mapper.findPendingScheduleIdsByApplications(applicationIds)).thenReturn(ids);
    when(mapper.findPendingSchedulesForUpdate(ids)).thenReturn(List.of(schedules));
  }

  private int sizeOfIds(InvocationOnMock invocation) {
    return invocation.<Collection<?>>getArgument(0).size();
  }

  private static Map<LocalDate, Long> countsOf(long count) {
    return Map.of(DATES.get(0), count, DATES.get(1), count);
  }

  private static JobPost job(JobStatus status) {
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", JOB_ID);
    ReflectionTestUtils.setField(post, "posterId", POSTER_ID);
    ReflectionTestUtils.setField(post, "status", status);
    return post;
  }

  private static JobApplication application(long id, long applicantId, ApplicationStatus status) {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", id);
    ReflectionTestUtils.setField(application, "jobPostId", JOB_ID);
    ReflectionTestUtils.setField(application, "applicantId", applicantId);
    ReflectionTestUtils.setField(application, "status", status);
    return application;
  }

  private static WorkSchedule schedule(long applicationId, Attendance attendance, CheckedBy by) {
    return new WorkSchedule(
        applicationId * 10,
        applicationId,
        null,
        TODAY,
        attendance,
        NOW,
        by,
        null,
        NOW.minusHours(3),
        CheckinType.SELF,
        null,
        0);
  }
}
