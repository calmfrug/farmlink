package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.CheckinType;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.NewDispute;
import com.farmlink.application.domain.ScheduleOwner;
import com.farmlink.application.domain.WorkSchedule;
import com.farmlink.application.dto.DisputeRequest;
import com.farmlink.application.dto.ScheduleItem;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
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

class ApplicationDisputeServiceTest {

  private static final long SCHEDULE_ID = 11L;
  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final DisputeRequest REQUEST = new DisputeRequest("출근을 신고했습니다.");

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
          new StaticListableBeanFactory(Map.of()).getBeanProvider(MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          TransactionOperations.withoutTransaction(),
          CLOCK);

  @Test
  @DisplayName("[APP-04] (E-21) 출근 신고 없이 NO_SHOW로 처리된 근무에 이의를 내면 409 INVALID_STATE이고 이의를 만들지 않는다")
  void noShowWithoutCheckinIsInvalidState() {
    givenOwned(ApplicationStatus.ACCEPTED);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID))
        .thenReturn(schedule(Attendance.NO_SHOW, CheckedBy.POSTER, null));

    assertInvalidState();

    verify(mapper, never()).insertDispute(any());
    verify(mapper, never()).markDisputed(any());
  }

  @Test
  @DisplayName("[APP-04] (E-21) 이미 DISPUTED인 근무에 다시 이의를 내면 409 INVALID_STATE이고 이의 행을 더하지 않는다")
  void alreadyDisputedIsInvalidState() {
    givenOwned(ApplicationStatus.ACCEPTED);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID))
        .thenReturn(schedule(Attendance.DISPUTED, CheckedBy.POSTER, checkinAt()));

    assertInvalidState();

    verify(mapper, never()).insertDispute(any());
  }

  @Test
  @DisplayName("[APP-04] (E-21) 지원이 ACCEPTED가 아니면 이의는 409 INVALID_STATE이고 근무를 읽지 않는다")
  void notAcceptedIsInvalidState() {
    givenOwned(ApplicationStatus.COMPLETED);

    assertInvalidState();

    verify(mapper, never()).findScheduleByIdForUpdate(any());
  }

  @Test
  @DisplayName("[APP-04] (E-21) 그 근무의 작업자가 아닌 회원이 이의를 내면 403 FORBIDDEN이고 이의를 만들지 않는다")
  void strangerIsForbidden() {
    long stranger = 99L;
    givenOwned(ApplicationStatus.ACCEPTED);

    assertThatThrownBy(() -> service.dispute(SCHEDULE_ID, stranger, REQUEST))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).insertDispute(any());
    verify(mapper, never()).markDisputed(any());
  }

  @Test
  @DisplayName(
      "[APP-04] (E-21) 이의는 일반 SELECT, 공고, 회원, 지원, 근무, 이의 INSERT 순으로 잠그고 이의 시각을 Clock으로 기록한다")
  void locksInOrderAndRecordsClockTime() {
    givenOwned(ApplicationStatus.ACCEPTED);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID))
        .thenReturn(schedule(Attendance.NO_SHOW, CheckedBy.POSTER, checkinAt()));

    service.dispute(SCHEDULE_ID, WORKER_ID, REQUEST);

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(mapper).findScheduleOwner(SCHEDULE_ID);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(List.of(WORKER_ID, POSTER_ID));
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
    order.verify(mapper).findScheduleByIdForUpdate(SCHEDULE_ID);
    order.verify(mapper).markDisputed(SCHEDULE_ID);
    order
        .verify(mapper)
        .insertDispute(
            new NewDispute(
                SCHEDULE_ID,
                APPLICATION_ID,
                WORKER_ID,
                POSTER_ID,
                "출근을 신고했습니다.",
                LocalDateTime.of(2031, 4, 1, 10, 0),
                LocalDateTime.of(2031, 4, 1, 12, 0)));
  }

  @Test
  @DisplayName("[APP-04] (E-21) 이의가 바꾼 근무가 없으면 예외를 던지고 이의를 만들지 않는다")
  void unchangedRowFails() {
    givenOwned(ApplicationStatus.ACCEPTED);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID))
        .thenReturn(schedule(Attendance.NO_SHOW, CheckedBy.POSTER, checkinAt()));
    when(mapper.markDisputed(SCHEDULE_ID)).thenReturn(0);

    assertThatThrownBy(() -> service.dispute(SCHEDULE_ID, WORKER_ID, REQUEST))
        .isInstanceOf(IllegalStateException.class);
    verify(mapper, never()).insertDispute(any());
  }

  @Test
  @DisplayName(
      "[APP-04] 노쇼로 처리한 날 + 3일이 오늘인 근무를 작업자가 조회하면 disputable true이고, 구인자 조회와 하루 더 지난 근무는 false다")
  void disputableIsTrueOnlyForWorkerWithinDeadline() {
    when(mapper.findRowById(APPLICATION_ID, TODAY)).thenReturn(row(TODAY.minusDays(6)));
    List<WorkSchedule> onDeadline = List.of(reportedNoShow(TODAY.minusDays(3).atTime(23, 59, 59)));
    List<WorkSchedule> pastDeadline =
        List.of(reportedNoShow(TODAY.minusDays(4).atTime(23, 59, 59)));
    when(mapper.findSchedulesByApplication(APPLICATION_ID))
        .thenReturn(onDeadline, onDeadline, pastDeadline);

    List<ScheduleItem> workerView = service.getSchedules(APPLICATION_ID, WORKER_ID);
    List<ScheduleItem> posterView = service.getSchedules(APPLICATION_ID, POSTER_ID);

    assertThat(workerView).extracting(ScheduleItem::disputable).containsExactly(true);
    assertThat(posterView).extracting(ScheduleItem::disputable).containsExactly(false);
    assertThat(service.getSchedules(APPLICATION_ID, WORKER_ID))
        .extracting(ScheduleItem::disputable)
        .containsExactly(false);
  }

  private void givenOwned(ApplicationStatus status) {
    when(mapper.findScheduleOwner(SCHEDULE_ID))
        .thenReturn(new ScheduleOwner(APPLICATION_ID, JOB_ID, WORKER_ID));
    JobPost post = mock(JobPost.class);
    when(post.getId()).thenReturn(JOB_ID);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(post.getLastWorkDate()).thenReturn(TODAY.minusDays(3));
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(post);
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "status", status);
    when(mapper.findByIdForUpdate(APPLICATION_ID)).thenReturn(application);
    when(mapper.markDisputed(SCHEDULE_ID)).thenReturn(1);
  }

  private static LocalDateTime checkinAt() {
    return LocalDateTime.of(2031, 4, 1, 8, 30);
  }

  private static WorkSchedule schedule(
      Attendance attendance, CheckedBy checkedBy, LocalDateTime checkinAt) {
    return new WorkSchedule(
        SCHEDULE_ID,
        APPLICATION_ID,
        WORKER_ID,
        TODAY,
        attendance,
        LocalDateTime.of(2031, 4, 1, 10, 0),
        checkedBy,
        LocalTime.of(8, 0),
        checkinAt,
        checkinAt == null ? null : CheckinType.SELF,
        "123456",
        0);
  }

  private static WorkSchedule reportedNoShow(LocalDateTime checkedAt) {
    return schedule(Attendance.NO_SHOW, CheckedBy.POSTER, checkinAt())
        .withAttendance(Attendance.NO_SHOW, checkedAt, CheckedBy.POSTER);
  }

  private static ApplicationRow row(LocalDate lastWorkDate) {
    return new ApplicationRow(
        APPLICATION_ID,
        ApplicationStatus.ACCEPTED,
        null,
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
        lastWorkDate,
        lastWorkDate,
        120000,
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
        false);
  }

  private void assertInvalidState() {
    assertThatThrownBy(() -> service.dispute(SCHEDULE_ID, WORKER_ID, REQUEST))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }
}
