package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsLastArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.PendingSchedule;
import com.farmlink.application.domain.WaitingApplication;
import com.farmlink.application.domain.WorkSchedule;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.application.service.BackfillShortException;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationCancelServiceTest {

  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final List<LocalDate> DATES =
      List.of(LocalDate.of(2031, 4, 1), LocalDate.of(2031, 4, 2));
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final ApplicationBackfillService backfillService = mock(ApplicationBackfillService.class);
  private final ApplicationService service =
      new ApplicationService(
          mapper,
          jobService,
          memberService,
          mock(SettlementService.class),
          mock(NotificationService.class),
          backfillService,
          new StaticListableBeanFactory(Map.of())
              .getBeanProvider(com.farmlink.common.block.MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          TransactionOperations.withoutTransaction(),
          CLOCK);

  @Test
  @DisplayName("[APP-01] CANCELED 지원을 다시 취소하면 409 INVALID_STATE이고 갱신하지 않는다")
  void canceledIsInvalidState() {
    givenApplication(ApplicationStatus.CANCELED);

    assertInvalidState();

    verify(mapper, never()).cancel(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-01] REJECTED 지원을 취소하면 409 INVALID_STATE이고 갱신하지 않는다")
  void rejectedIsInvalidState() {
    givenApplication(ApplicationStatus.REJECTED);

    assertInvalidState();

    verify(mapper, never()).cancel(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-02] (E-16) 마지막 작업일이 어제인 ACCEPTED 지원을 취소하면 409 INVALID_STATE이고 갱신하지 않는다")
  void acceptedAfterLastWorkDateIsInvalidState() {
    JobPost post = givenApplication(ApplicationStatus.ACCEPTED);
    when(post.getLastWorkDate()).thenReturn(LocalDate.of(2031, 3, 31));

    assertInvalidState();

    verify(mapper, never()).cancel(any(), any(), any(), any(), any());
    verify(mapper, never()).attendLocked(any(), any());
    verify(mapper, never()).deletePendingByIds(any());
    verify(jobService, never()).decreaseAccepted(any(), any(), any());
  }

  @Test
  @DisplayName(
      "[APP-02] (E-16) ACCEPTED 취소는 오늘 이전 PENDING을 ATTENDED로, 오늘 이후를 삭제하고 고른 날짜의 수락 인원을 줄인다")
  void acceptedCancelProcessesSchedules() {
    JobPost post = givenApplication(ApplicationStatus.ACCEPTED);
    when(post.getLastWorkDate()).thenReturn(LocalDate.of(2031, 4, 1));
    when(mapper.findWorkDates(APPLICATION_ID)).thenReturn(DATES);
    givenPendingSchedules();

    service.cancel(APPLICATION_ID, WORKER_ID, null);

    LocalDateTime now = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
    verify(mapper).attendLocked(List.of(31L), now);
    verify(mapper).deletePendingByIds(List.of(32L));
    verify(mapper)
        .cancel(APPLICATION_ID, ApplicationStatus.ACCEPTED, CanceledBy.APPLICANT, now, null);
    verify(jobService).decreaseAccepted(post, DATES, LocalDate.of(2031, 4, 1));
  }

  @Test
  @DisplayName("[APP-01] APPLIED 취소는 근무를 건드리지 않고 accepted_count도 줄이지 않는다")
  void appliedCancelLeavesSchedulesAndCount() {
    givenApplication(ApplicationStatus.APPLIED);

    service.cancel(APPLICATION_ID, WORKER_ID, null);

    verify(mapper, never()).findPendingSchedulesForUpdate(any());
    verify(mapper, never()).attendLocked(any(), any());
    verify(mapper, never()).deletePendingByIds(any());
    verify(jobService, never()).decreaseAccepted(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-02] APPLIED 취소는 job_post, member FOR SHARE, 지원 잠금 순서로 호출한다")
  void appliedCancelLocksInOrder() {
    givenApplication(ApplicationStatus.APPLIED);

    service.cancel(APPLICATION_ID, WORKER_ID, null);

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(List.of(WORKER_ID, POSTER_ID));
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
  }

  @Test
  @DisplayName("[APP-02] ACCEPTED 취소는 잠금 순서 뒤에 PENDING 근무 FOR UPDATE, 출근 처리, 삭제 순서로 호출한다")
  void acceptedCancelLocksAndProcessesInOrder() {
    JobPost post = givenApplication(ApplicationStatus.ACCEPTED);
    when(post.getLastWorkDate()).thenReturn(LocalDate.of(2031, 4, 1));
    givenPendingSchedules();

    service.cancel(APPLICATION_ID, WORKER_ID, null);

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(List.of(WORKER_ID, POSTER_ID));
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
    order.verify(mapper).findPendingSchedulesForUpdate(List.of(31L, 32L));
    order.verify(mapper).attendLocked(eq(List.of(31L)), any());
    order.verify(mapper).deletePendingByIds(List.of(32L));
  }

  private void givenPendingSchedules() {
    List<Long> ids = List.of(31L, 32L);
    when(mapper.findPendingScheduleIdsByApplications(List.of(APPLICATION_ID))).thenReturn(ids);
    when(mapper.findPendingSchedulesForUpdate(ids))
        .thenReturn(
            List.of(
                new PendingSchedule(31L, LocalDate.of(2031, 3, 31), null),
                new PendingSchedule(32L, LocalDate.of(2031, 4, 1), null)));
    when(mapper.attendLocked(any(), any())).thenReturn(1);
    when(mapper.deletePendingByIds(any())).thenReturn(1);
  }

  @Test
  @DisplayName(
      "[APP-05] ACCEPTED 취소는 job_post FOR UPDATE, 승계 후보 SELECT, member(승계 후보는 FOR UPDATE, 당사자는 FOR SHARE), 지원 FOR UPDATE(id 오름차순), 근무 처리 순서로 호출한다")
  void acceptedCancelWithWaitingLocksInOrder() {
    JobPost post = givenApplication(ApplicationStatus.ACCEPTED);
    when(post.getLastWorkDate()).thenReturn(LocalDate.of(2031, 4, 10));
    when(post.getFirstWorkDate()).thenReturn(LocalDate.of(2031, 4, 5));
    when(mapper.findWorkDates(APPLICATION_ID)).thenReturn(DATES);
    when(jobService.findFullDates(post, DATES)).thenReturn(DATES);
    List<WaitingApplication> waiting =
        List.of(new WaitingApplication(2L, 11L), new WaitingApplication(8L, 12L));
    when(backfillService.findWaiting(JOB_ID, DATES)).thenReturn(waiting);
    when(backfillService.findAhead(any(), any(), any())).then(returnsLastArg());

    givenLockedWaiting(ApplicationStatus.APPLIED, ApplicationStatus.APPLIED);
    givenPendingSchedules();

    service.cancel(APPLICATION_ID, WORKER_ID, null);

    InOrder order = inOrder(jobService, backfillService, memberService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(backfillService).findWaiting(JOB_ID, DATES);
    order.verify(backfillService).findAhead(post, DATES, waiting);
    order.verify(memberService).lockMixedInRuns(List.of(11L, 12L), List.of(WORKER_ID, POSTER_ID));
    order.verify(mapper).findByIdsForUpdate(new TreeSet<>(List.of(2L, APPLICATION_ID, 8L)));
    order.verify(mapper).findPendingSchedulesForUpdate(List.of(31L, 32L));
    order
        .verify(backfillService)
        .acceptWaiting(eq(post), eq(DATES), any(), eq(false), any(), any());
  }

  @Test
  @DisplayName("[APP-05] 미리 계산한 앞쪽 대기자의 member와 지원만 잠그고, 잠그지 않은 대기자가 남았다고 승계에 알린다")
  void locksOnlyWaitingAhead() {
    JobPost post = givenBackfillableCancel();
    List<WaitingApplication> waiting = threeWaiting();
    when(backfillService.findWaiting(JOB_ID, DATES)).thenReturn(waiting);
    when(backfillService.findAhead(post, DATES, waiting)).thenReturn(waiting.subList(0, 1));
    givenLockedWaiting(ApplicationStatus.APPLIED, ApplicationStatus.APPLIED);

    service.cancel(APPLICATION_ID, WORKER_ID, null);

    verify(memberService).lockMixedInRuns(List.of(11L), List.of(WORKER_ID, POSTER_ID));
    verify(mapper).findByIdsForUpdate(new TreeSet<>(List.of(2L, APPLICATION_ID)));
    verify(backfillService)
        .acceptWaiting(eq(post), eq(DATES), eq(waiting.subList(0, 1)), eq(true), any(), any());
  }

  @Test
  @DisplayName("[APP-05] 앞쪽 대기자로 빈 날짜가 차지 않으면 미리 계산하지 않고 대기자 전원을 잠가 한 번 다시 취소한다")
  void relocksAllWaitingWhenAheadIsShort() {
    JobPost post = givenBackfillableCancel();
    List<WaitingApplication> waiting = threeWaiting();
    when(backfillService.findWaiting(JOB_ID, DATES)).thenReturn(waiting);
    when(backfillService.findAhead(post, DATES, waiting)).thenReturn(waiting.subList(0, 1));
    givenLockedWaiting(ApplicationStatus.APPLIED, ApplicationStatus.APPLIED);
    doThrow(new BackfillShortException())
        .when(backfillService)
        .acceptWaiting(any(), any(), any(), eq(true), any(), any());

    service.cancel(APPLICATION_ID, WORKER_ID, null);

    InOrder order = inOrder(backfillService, memberService);
    order.verify(memberService).lockMixedInRuns(List.of(11L), List.of(WORKER_ID, POSTER_ID));
    order
        .verify(memberService)
        .lockMixedInRuns(List.of(11L, 12L, 13L), List.of(WORKER_ID, POSTER_ID));
    order
        .verify(backfillService)
        .acceptWaiting(
            eq(post),
            eq(DATES),
            eq(List.of(waiting.get(0), waiting.get(2))),
            eq(false),
            any(),
            any());
    verify(backfillService, times(1)).findAhead(any(), any(), any());
    verify(backfillService, times(2))
        .acceptWaiting(any(), any(), any(), anyBoolean(), any(), any());
  }

  @Test
  @DisplayName("[APP-05] 잠근 뒤 지원자가 ACTIVE가 아니거나 지원이 APPLIED가 아닌 대기자는 승계 후보에서 뺀다")
  void dropsWaitingThatChangedBeforeLock() {
    JobPost post = givenApplication(ApplicationStatus.ACCEPTED);
    when(post.getLastWorkDate()).thenReturn(LocalDate.of(2031, 4, 10));
    when(post.getFirstWorkDate()).thenReturn(LocalDate.of(2031, 4, 5));
    when(mapper.findWorkDates(APPLICATION_ID)).thenReturn(DATES);
    when(jobService.findFullDates(post, DATES)).thenReturn(DATES);
    WaitingApplication acceptable = new WaitingApplication(10L, 13L);
    when(backfillService.findWaiting(JOB_ID, DATES))
        .thenReturn(
            List.of(new WaitingApplication(2L, 11L), new WaitingApplication(8L, 12L), acceptable));
    when(backfillService.findAhead(any(), any(), any())).then(returnsLastArg());
    givenLockedWaiting(ApplicationStatus.CANCELED, ApplicationStatus.APPLIED);

    service.cancel(APPLICATION_ID, WORKER_ID, null);

    verify(backfillService)
        .acceptWaiting(eq(post), eq(DATES), eq(List.of(acceptable)), eq(false), any(), any());
  }

  private JobPost givenBackfillableCancel() {
    JobPost post = givenApplication(ApplicationStatus.ACCEPTED);
    when(post.getLastWorkDate()).thenReturn(LocalDate.of(2031, 4, 10));
    when(post.getFirstWorkDate()).thenReturn(LocalDate.of(2031, 4, 5));
    when(mapper.findWorkDates(APPLICATION_ID)).thenReturn(DATES);
    when(jobService.findFullDates(post, DATES)).thenReturn(DATES);
    return post;
  }

  private static List<WaitingApplication> threeWaiting() {
    return List.of(
        new WaitingApplication(2L, 11L),
        new WaitingApplication(8L, 12L),
        new WaitingApplication(10L, 13L));
  }

  @Test
  @DisplayName("[APP-01] 당사자가 아닌 회원이 취소하면 403 FORBIDDEN이고 갱신하지 않는다")
  void strangerIsForbidden() {
    givenApplication(ApplicationStatus.APPLIED);

    assertThatThrownBy(() -> service.cancel(APPLICATION_ID, 99L, null))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).cancel(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-01] APPLIED 지원을 작업자가 취소하면 고정 시계의 시각과 APPLICANT로 갱신한다")
  void cancelsWithFixedClock() {
    givenApplication(ApplicationStatus.APPLIED);

    service.cancel(APPLICATION_ID, WORKER_ID, "사정이 생겼습니다.");

    verify(mapper)
        .cancel(
            APPLICATION_ID,
            ApplicationStatus.APPLIED,
            CanceledBy.APPLICANT,
            LocalDateTime.of(2031, 4, 1, 12, 0, 0),
            "사정이 생겼습니다.");
  }

  @ParameterizedTest
  @EnumSource(
      value = ApplicationStatus.class,
      names = {"APPLIED", "ACCEPTED"})
  @DisplayName("[APP-01] 취소가 바꾼 행이 없으면 예외를 던지고 수락 인원을 줄이지 않는다")
  void unchangedRowFails(ApplicationStatus status) {
    JobPost post = givenApplication(status);
    when(post.getLastWorkDate()).thenReturn(LocalDate.of(2031, 4, 1));
    when(mapper.cancel(any(), any(), any(), any(), any())).thenReturn(0);

    assertThatThrownBy(() -> service.cancel(APPLICATION_ID, WORKER_ID, null))
        .isInstanceOf(IllegalStateException.class);
    verify(jobService, never()).decreaseAccepted(any(), any(), any());
  }

  @Test
  @DisplayName(
      "[APP-01] 남은 날 취소는 job_post, member FOR SHARE, 지원, 근무 잠금 순서로 호출하고 고정 시계의 오늘부터 남은 날만 지운다")
  void cancelRemainingLocksInOrder() {
    JobPost post = givenApplication(ApplicationStatus.ACCEPTED);
    givenSchedules(
        pending(21L, LocalDate.of(2031, 3, 31)),
        pending(22L, LocalDate.of(2031, 4, 1)),
        pending(23L, LocalDate.of(2031, 4, 2)));
    when(mapper.deletePendingByIds(List.of(22L, 23L))).thenReturn(2);
    when(mapper.deleteDates(APPLICATION_ID, DATES)).thenReturn(2);

    service.cancelRemaining(APPLICATION_ID, WORKER_ID);

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(List.of(WORKER_ID, POSTER_ID), WORKER_ID);
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
    order.verify(mapper).findPendingSchedulesForUpdate(List.of(22L, 23L));
    order.verify(mapper).deletePendingByIds(List.of(22L, 23L));
    order.verify(mapper).deleteDates(APPLICATION_ID, DATES);
    order.verify(jobService).decreaseAccepted(post, DATES, LocalDate.of(2031, 4, 1));
    verify(mapper, never()).cancel(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-01] 지운 고른 날짜 수가 지운 근무 수와 다르면 예외를 던지고 수락 인원을 줄이지 않는다")
  void cancelRemainingWithMissingDatesFails() {
    givenApplication(ApplicationStatus.ACCEPTED);
    givenSchedules(
        pending(21L, LocalDate.of(2031, 3, 31)),
        pending(22L, LocalDate.of(2031, 4, 1)),
        pending(23L, LocalDate.of(2031, 4, 2)));
    when(mapper.deletePendingByIds(List.of(22L, 23L))).thenReturn(2);
    when(mapper.deleteDates(APPLICATION_ID, DATES)).thenReturn(1);

    assertThatThrownBy(() -> service.cancelRemaining(APPLICATION_ID, WORKER_ID))
        .isInstanceOf(IllegalStateException.class);
    verify(jobService, never()).decreaseAccepted(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-01] 작업자가 아닌 구인자와 제3자가 남은 날을 취소하면 403 FORBIDDEN이고 근무를 지우지 않는다")
  void cancelRemainingByOthersIsForbidden() {
    givenApplication(ApplicationStatus.ACCEPTED);

    for (long memberId : List.of(POSTER_ID, 99L)) {
      assertThatThrownBy(() -> service.cancelRemaining(APPLICATION_ID, memberId))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    verify(mapper, never()).deletePendingByIds(any());
  }

  private void givenSchedules(WorkSchedule... schedules) {
    when(mapper.findSchedulesByApplication(APPLICATION_ID)).thenReturn(List.of(schedules));
  }

  private WorkSchedule pending(long id, LocalDate workDate) {
    return new WorkSchedule(
        id,
        APPLICATION_ID,
        WORKER_ID,
        workDate,
        Attendance.PENDING,
        null,
        null,
        null,
        null,
        null,
        null,
        0);
  }

  private void assertInvalidState() {
    assertThatThrownBy(() -> service.cancel(APPLICATION_ID, WORKER_ID, null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }

  private void givenLockedWaiting(ApplicationStatus second, ApplicationStatus tenth) {
    when(memberService.lockMixedInRuns(any(), any()))
        .thenReturn(
            List.of(
                new MemberLock(11L, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(12L, MemberType.USER, MemberStatus.SUSPENDED),
                new MemberLock(13L, MemberType.USER, MemberStatus.ACTIVE)));
    JobApplication canceling = mapper.findById(APPLICATION_ID);
    when(mapper.findByIdsForUpdate(any()))
        .thenReturn(
            List.of(
                locked(2L, second),
                canceling,
                locked(8L, ApplicationStatus.APPLIED),
                locked(10L, tenth)));
  }

  private static JobApplication locked(long id, ApplicationStatus status) {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", id);
    ReflectionTestUtils.setField(application, "status", status);
    return application;
  }

  private JobPost givenApplication(ApplicationStatus status) {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "jobPostId", JOB_ID);
    ReflectionTestUtils.setField(application, "applicantId", WORKER_ID);
    ReflectionTestUtils.setField(application, "status", status);
    JobPost post = mock(JobPost.class);
    when(post.getId()).thenReturn(JOB_ID);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(post.getFirstWorkDate()).thenReturn(LocalDate.of(2031, 4, 1));
    when(mapper.findById(APPLICATION_ID)).thenReturn(application);
    when(mapper.findByIdForUpdate(APPLICATION_ID)).thenReturn(application);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(post);
    when(mapper.cancel(any(), any(), any(), any(), any())).thenReturn(1);
    when(mapper.findRowById(eq(APPLICATION_ID), any()))
        .thenReturn(
            new ApplicationRow(
                APPLICATION_ID,
                ApplicationStatus.CANCELED,
                CanceledBy.APPLICANT,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                JOB_ID,
                "공고",
                JobStatus.OPEN,
                null,
                null,
                1,
                null,
                null,
                null,
                0,
                null,
                null,
                POSTER_ID,
                "구인자",
                null,
                WORKER_ID,
                "작업자",
                null,
                "SPROUT",
                0L,
                0,
                0,
                0,
                false,
                false,
                false));
    return post;
  }
}
