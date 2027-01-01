package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.ScheduleOwner;
import com.farmlink.application.domain.WorkSchedule;
import com.farmlink.application.dto.AttendanceChoice;
import com.farmlink.application.dto.AttendanceRequest;
import com.farmlink.application.dto.AttendanceResult;
import com.farmlink.application.dto.AttendanceResult.AttendanceApplicationStatus;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationAttendanceServiceTest {

  private static final long SCHEDULE_ID = 11L;
  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final ApplicationService service =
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
          CLOCK);

  @Test
  @DisplayName("[APP-04] (E-10) 하루라도 ATTENDED면 마지막 날 처리 뒤 COMPLETED이고 finished_at을 기록한다")
  void anyAttendedCompletes() {
    givenAcceptedApplication(ApplicationStatus.ACCEPTED);
    givenPending(TODAY);
    when(mapper.findSchedulesByApplication(APPLICATION_ID))
        .thenReturn(
            List.of(
                schedule(1L, TODAY.minusDays(1), Attendance.NO_SHOW),
                schedule(SCHEDULE_ID, TODAY, Attendance.ATTENDED)));

    AttendanceResult result = check(AttendanceChoice.ATTENDED);

    assertThat(result.applicationStatus()).isEqualTo(AttendanceApplicationStatus.COMPLETED);
    verify(mapper)
        .finish(APPLICATION_ID, ApplicationStatus.COMPLETED, LocalDateTime.of(2031, 4, 1, 12, 0));
  }

  @Test
  @DisplayName("[APP-04] 근무 2일 중 1일만 처리하면 applicationStatus ACCEPTED이고 finished_at을 기록하지 않는다")
  void partialStaysAccepted() {
    givenAcceptedApplication(ApplicationStatus.ACCEPTED);
    givenPending(TODAY);
    when(mapper.findSchedulesByApplication(APPLICATION_ID))
        .thenReturn(
            List.of(
                schedule(SCHEDULE_ID, TODAY, Attendance.ATTENDED),
                schedule(2L, TODAY.plusDays(1), Attendance.PENDING)));

    AttendanceResult result = check(AttendanceChoice.ATTENDED);

    assertThat(result.applicationStatus()).isEqualTo(AttendanceApplicationStatus.ACCEPTED);
    assertThat(result.schedule().checkedBy()).isEqualTo(CheckedBy.POSTER);
    verify(mapper, never()).finish(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] 이미 ATTENDED인 근무를 NO_SHOW로 다시 체크하면 409 INVALID_STATE이고 갱신하지 않는다")
  void alreadyCheckedIsInvalidState() {
    givenAcceptedApplication(ApplicationStatus.ACCEPTED);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID))
        .thenReturn(schedule(SCHEDULE_ID, TODAY, Attendance.ATTENDED));

    assertInvalidState();

    verify(mapper, never()).markAttendance(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] CANCELED 지원의 ATTENDED(SYSTEM) 근무를 체크하면 409 INVALID_STATE이고 갱신하지 않는다")
  void canceledApplicationIsInvalidState() {
    givenAcceptedApplication(ApplicationStatus.CANCELED);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID))
        .thenReturn(
            new WorkSchedule(
                SCHEDULE_ID,
                APPLICATION_ID,
                WORKER_ID,
                TODAY.minusDays(1),
                Attendance.ATTENDED,
                null,
                CheckedBy.SYSTEM,
                LocalTime.of(8, 0),
                null,
                null,
                "123456",
                0));

    assertInvalidState();

    verify(mapper, never()).markAttendance(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName(
      "[APP-04] (D62) 경쟁한 취소로 지원이 CANCELED되고 근무 행이 지워지면 409 INVALID_STATE이고 지원 상태 판정에서 멈춘다")
  void racedCancelStopsAtApplicationStatus() {
    givenAcceptedApplication(ApplicationStatus.CANCELED);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID)).thenReturn(null);

    assertInvalidState();

    verify(mapper, never()).findScheduleByIdForUpdate(any());
    verify(mapper, never()).markAttendance(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] 잠근 뒤 다시 읽은 지원은 ACCEPTED인데 근무 행이 없으면 409 INVALID_STATE다")
  void missingScheduleIsInvalidState() {
    givenAcceptedApplication(ApplicationStatus.ACCEPTED);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID)).thenReturn(null);

    assertInvalidState();

    verify(mapper, never()).markAttendance(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] 출근 체크는 일반 SELECT, 공고, 회원, 지원, 근무 순으로 잠그고 각 잠금을 한 번만 건다")
  void locksInOrder() {
    givenAcceptedApplication(ApplicationStatus.ACCEPTED);
    givenPending(TODAY);
    when(mapper.findSchedulesByApplication(APPLICATION_ID))
        .thenReturn(List.of(schedule(SCHEDULE_ID, TODAY, Attendance.ATTENDED)));

    service.checkAttendance(
        SCHEDULE_ID, POSTER_ID, new AttendanceRequest(AttendanceChoice.ATTENDED));

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(mapper).findScheduleOwner(SCHEDULE_ID);
    order.verify(jobService).lockOwnedForUpdate(JOB_ID, POSTER_ID);
    order.verify(memberService).lockForShare(List.of(WORKER_ID, POSTER_ID));
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
    order.verify(mapper).findScheduleByIdForUpdate(SCHEDULE_ID);
    order
        .verify(mapper)
        .markAttendance(
            SCHEDULE_ID,
            Attendance.PENDING,
            Attendance.ATTENDED,
            java.time.LocalDateTime.of(2031, 4, 1, 12, 0, 0),
            CheckedBy.POSTER);
    verify(jobService, times(1)).lockOwnedForUpdate(JOB_ID, POSTER_ID);
    verify(memberService, times(1)).lockForShare(any());
    verify(mapper, times(1)).findByIdForUpdate(APPLICATION_ID);
    verify(mapper, times(1)).findScheduleByIdForUpdate(SCHEDULE_ID);
  }

  @Test
  @DisplayName("[APP-04] 출근 체크가 바꾼 근무가 없으면 예외를 던지고 지원을 끝내지 않는다")
  void unchangedScheduleFails() {
    givenAcceptedApplication(ApplicationStatus.ACCEPTED);
    givenPending(TODAY);
    when(mapper.findSchedulesByApplication(APPLICATION_ID))
        .thenReturn(List.of(schedule(SCHEDULE_ID, TODAY, Attendance.ATTENDED)));
    when(mapper.markAttendance(any(), any(), any(), any(), any())).thenReturn(0);

    assertThatThrownBy(() -> check(AttendanceChoice.ATTENDED))
        .isInstanceOf(IllegalStateException.class);
    verify(mapper, never()).finish(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] 지원을 끝낼 때 바꾼 행이 없으면 예외를 던져 되돌린다")
  void unchangedFinishFails() {
    givenAcceptedApplication(ApplicationStatus.ACCEPTED);
    givenPending(TODAY);
    when(mapper.findSchedulesByApplication(APPLICATION_ID))
        .thenReturn(List.of(schedule(SCHEDULE_ID, TODAY, Attendance.ATTENDED)));
    when(mapper.finish(any(), any(), any())).thenReturn(0);

    assertThatThrownBy(() -> check(AttendanceChoice.ATTENDED))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("[APP-04] 구인자가 아닌 회원이 출근을 체크하면 403 FORBIDDEN이고 갱신하지 않는다")
  void notPosterIsForbidden() {
    long stranger = 99L;
    givenAcceptedApplication(ApplicationStatus.ACCEPTED);
    when(jobService.lockOwnedForUpdate(JOB_ID, stranger))
        .thenThrow(new BusinessException(ErrorCode.FORBIDDEN));

    assertThatThrownBy(() ->
            service.checkAttendance(
                SCHEDULE_ID, stranger, new AttendanceRequest(AttendanceChoice.ATTENDED)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).markAttendance(any(), any(), any(), any(), any());
    verify(mapper, never()).finish(any(), any(), any());
  }

  private void givenPending(LocalDate workDate) {
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID))
        .thenReturn(schedule(SCHEDULE_ID, workDate, Attendance.PENDING));
  }

  private void givenAcceptedApplication(ApplicationStatus status) {
    when(mapper.findScheduleOwner(SCHEDULE_ID))
        .thenReturn(new ScheduleOwner(APPLICATION_ID, JOB_ID, WORKER_ID));
    JobPost post = mock(JobPost.class);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(post.getStartTime()).thenReturn(LocalTime.of(8, 0));
    when(jobService.lockOwnedForUpdate(JOB_ID, POSTER_ID)).thenReturn(post);
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "status", status);
    when(mapper.findByIdForUpdate(APPLICATION_ID)).thenReturn(application);
    when(mapper.markAttendance(any(), any(), any(), any(), any())).thenReturn(1);
    when(mapper.finish(any(), any(), any())).thenReturn(1);
  }

  private static WorkSchedule schedule(long id, LocalDate date, Attendance attendance) {
    return new WorkSchedule(
        id,
        APPLICATION_ID,
        WORKER_ID,
        date,
        attendance,
        null,
        null,
        LocalTime.of(8, 0),
        null,
        null,
        "123456",
        0);
  }

  private AttendanceResult check(AttendanceChoice choice) {
    return service.checkAttendance(SCHEDULE_ID, POSTER_ID, new AttendanceRequest(choice));
  }

  private void assertInvalidState() {
    assertThatThrownBy(() -> check(AttendanceChoice.NO_SHOW))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }
}
