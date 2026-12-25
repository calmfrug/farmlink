package com.farmlink.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.CheckinType;
import com.farmlink.application.domain.JobApplication;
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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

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
  private final ApplicationService service =
      new ApplicationService(
          mapper,
          jobService,
          memberService,
          mock(SettlementService.class),
          notificationService,
          mock(ApplicationBackfillService.class),
          new StaticListableBeanFactory(Map.of())
              .getBeanProvider(com.farmlink.common.block.MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          CLOCK);

  @BeforeEach
  void stubLockedWrites() {
    when(mapper.cancelLocked(any(), any(), any(), any()))
        .thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).size());
  }

  @Test
  @DisplayName("[JOB-05] 정원이 찬 공고를 취소해도 재오픈하지 않는다: 공고가 CANCELED로 읽혀 accepted_count만 줄인다")
  void doesNotReopen() {
    JobPost canceled = job(JobStatus.CANCELED);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(canceled);
    stubActive(List.of(application(11, 21, ApplicationStatus.ACCEPTED)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    verify(jobService).decreaseAccepted(canceled, DATES, TODAY);
    verify(mapper).cancel(11L, CanceledBy.POSTER, NOW, REASON);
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

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(java.util.Set.of(POSTER_ID, 21L));
    order.verify(mapper).findActiveByJobForUpdate(JOB_ID);
    order.verify(mapper).cancelLocked(List.of(11L), CanceledBy.POSTER, NOW, REASON);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(mapper).lockPendingScheduleIds(12L);
    order.verify(mapper).attendPendingBefore(12L, TODAY, NOW);
    order.verify(mapper).deletePendingFrom(12L, TODAY);
    order.verify(mapper).cancel(12L, CanceledBy.POSTER, NOW, REASON);
    verify(memberService, times(1)).lockForShare(any());
    verify(mapper, times(1)).findActiveByJobForUpdate(JOB_ID);
    verify(mapper, times(1)).lockPendingScheduleIds(any());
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
            passedMidnight);
    JobPost job = job(JobStatus.CANCELED);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job);
    stubActive(
        List.of(
            application(11, 30, ApplicationStatus.APPLIED),
            application(12, 21, ApplicationStatus.ACCEPTED)));

    new JobCanceledListener(lateService)
        .onJobCanceled(new JobCanceledEvent(JOB_ID, beforeMidnight, REASON, false));

    verify(mapper).cancelLocked(List.of(11L), CanceledBy.POSTER, beforeMidnight, REASON);
    verify(mapper).cancel(12L, CanceledBy.POSTER, beforeMidnight, REASON);
    verify(mapper).attendPendingBefore(12L, TODAY, beforeMidnight);
    verify(mapper).deletePendingFrom(12L, TODAY);
    verify(jobService).decreaseAccepted(job, DATES, TODAY);
  }

  @Test
  @DisplayName("[JOB-05] APPLIED 지원은 근무와 accepted_count를 건드리지 않고 CANCELED(POSTER)로 바꾼다")
  void appliedOnlyChangesApplication() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN));
    stubActive(List.of(application(11, 30, ApplicationStatus.APPLIED)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    verify(mapper).cancelLocked(List.of(11L), CanceledBy.POSTER, NOW, REASON);
    verify(mapper, never()).cancel(any(), any(), any(), any());
    verify(mapper, never()).attendPendingBefore(any(), any(), any());
    verify(mapper, never()).deletePendingFrom(any(), any());
    verify(jobService, never()).decreaseAccepted(any(), any(), any());
  }

  @Test
  @DisplayName(
      "[JOB-05] APPLIED 여러 건과 ACCEPTED가 섞이면 APPLIED는 한 문장으로 한 번, ACCEPTED는 한 건씩 취소하고 알림 작업자 목록은 지원 id 순서다")
  void cancelsAppliedInOneStatementAndAcceptedOneByOne() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN));
    stubActive(
        List.of(
            application(11, 31, ApplicationStatus.APPLIED),
            application(12, 22, ApplicationStatus.ACCEPTED),
            application(13, 32, ApplicationStatus.APPLIED),
            application(14, 21, ApplicationStatus.ACCEPTED)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    verify(mapper, times(1)).cancelLocked(List.of(11L, 13L), CanceledBy.POSTER, NOW, REASON);
    verify(mapper).cancel(12L, CanceledBy.POSTER, NOW, REASON);
    verify(mapper).cancel(14L, CanceledBy.POSTER, NOW, REASON);
    verify(mapper, never()).cancel(11L, CanceledBy.POSTER, NOW, REASON);
    verify(mapper, never()).cancel(13L, CanceledBy.POSTER, NOW, REASON);
    verify(notificationService)
        .notifyAll(List.of(31L, 22L, 32L, 21L), NotificationType.JOB_CANCELED, JOB_ID, null);
    InOrder order = inOrder(mapper);
    order.verify(mapper).findActiveByJobForUpdate(JOB_ID);
    order.verify(mapper).cancelLocked(List.of(11L, 13L), CanceledBy.POSTER, NOW, REASON);
    order.verify(mapper).lockPendingScheduleIds(12L);
    order.verify(mapper).cancel(12L, CanceledBy.POSTER, NOW, REASON);
    order.verify(mapper).lockPendingScheduleIds(14L);
    order.verify(mapper).cancel(14L, CanceledBy.POSTER, NOW, REASON);
  }

  @Test
  @DisplayName("[JOB-05] 취소할 APPLIED 지원이 없으면 APPLIED 일괄 취소 문을 부르지 않는다")
  void doesNotCallCancelLockedWithoutApplied() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN));
    stubActive(List.of(application(12, 21, ApplicationStatus.ACCEPTED)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, false);

    verify(mapper, never()).cancelLocked(any(), any(), any(), any());
    verify(mapper).cancel(12L, CanceledBy.POSTER, NOW, REASON);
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
    when(mapper.findSchedulesByApplication(12L))
        .thenReturn(List.of(schedule(12, Attendance.NO_SHOW, CheckedBy.POSTER)));
    when(mapper.findSchedulesByApplication(13L))
        .thenReturn(List.of(schedule(13, Attendance.DISPUTED, CheckedBy.POSTER)));
    when(mapper.findSchedulesByApplication(14L))
        .thenReturn(List.of(schedule(14, Attendance.ATTENDED, CheckedBy.POSTER)));

    service.cancelAllByJob(JOB_ID, NOW, REASON, true);

    verify(mapper).cancelLocked(List.of(11L), CanceledBy.POSTER, NOW, REASON);
    verify(mapper).cancel(14L, CanceledBy.POSTER, NOW, REASON);
    verify(mapper, never()).cancel(eq(12L), any(), any(), any());
    verify(mapper, never()).cancel(eq(13L), any(), any(), any());
    verify(mapper, never()).lockPendingScheduleIds(12L);
    verify(mapper, never()).lockPendingScheduleIds(13L);
    verify(notificationService)
        .notifyAll(List.of(31L, 24L), NotificationType.JOB_CANCELED, JOB_ID, null);
  }

  private void stubActive(List<JobApplication> active) {
    active.forEach(a -> when(mapper.findWorkDates(a.getId())).thenReturn(DATES));
    when(mapper.findActiveByJob(JOB_ID)).thenReturn(active);
    when(mapper.findActiveByJobForUpdate(JOB_ID)).thenReturn(active);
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
