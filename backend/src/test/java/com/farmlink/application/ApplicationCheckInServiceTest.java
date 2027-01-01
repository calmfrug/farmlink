package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.CheckinType;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.ScheduleOwner;
import com.farmlink.application.domain.WorkSchedule;
import com.farmlink.application.dto.CheckInRequest;
import com.farmlink.application.dto.CheckInResult;
import com.farmlink.application.dto.ScheduleItem;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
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

class ApplicationCheckInServiceTest {

  private static final long SCHEDULE_ID = 11L;
  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final long STRANGER_ID = 99L;
  private static final String CODE = "123456";
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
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
  @DisplayName(
      "[APP-04] (E-20) 오늘 PENDING 근무를 code 없이 신고하면 Clock 시각과 SELF를 남기고 잠금은 공고, 지원, 근무 순으로 한 번씩이다")
  void locksInOrderAndRecordsSelf() {
    givenApplication(ApplicationStatus.ACCEPTED);
    givenSchedule(schedule(TODAY, Attendance.PENDING, null, null, 0));

    CheckInResult result = service.checkIn(SCHEDULE_ID, WORKER_ID, new CheckInRequest(null));

    assertThat(result).isInstanceOf(CheckInResult.CheckedIn.class);
    InOrder order = inOrder(jobService, mapper);
    order.verify(mapper).findScheduleOwner(SCHEDULE_ID);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
    order.verify(mapper).findScheduleByIdForUpdate(SCHEDULE_ID);
    order.verify(mapper).markCheckin(SCHEDULE_ID, NOW, CheckinType.SELF);
    verifyNoInteractions(memberService);
  }

  @Test
  @DisplayName("[APP-04] (E-20) 맞는 code로 신고하면 CODE를 남긴다")
  void recordsCode() {
    givenApplication(ApplicationStatus.ACCEPTED);
    givenSchedule(schedule(TODAY, Attendance.PENDING, null, null, 0));

    service.checkIn(SCHEDULE_ID, WORKER_ID, new CheckInRequest(CODE));

    verify(mapper).markCheckin(SCHEDULE_ID, NOW, CheckinType.CODE);
  }

  @Test
  @DisplayName("[APP-04] (E-20) 출근 신고가 바꾼 근무가 없으면 예외를 던져 되돌린다")
  void unchangedRowFails() {
    givenApplication(ApplicationStatus.ACCEPTED);
    givenSchedule(schedule(TODAY, Attendance.PENDING, null, null, 0));
    when(mapper.markCheckin(any(), any(), any())).thenReturn(0);

    assertThatThrownBy(() -> service.checkIn(SCHEDULE_ID, WORKER_ID, new CheckInRequest(null)))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("[APP-04] (E-20) 틀린 code는 예외 없이 코드 불일치 결과를 돌려주고 실패 횟수만 올린다")
  void wrongCodeIsAResultNotAnException() {
    givenApplication(ApplicationStatus.ACCEPTED);
    givenSchedule(schedule(TODAY, Attendance.PENDING, null, null, 0));

    CheckInResult result = service.checkIn(SCHEDULE_ID, WORKER_ID, new CheckInRequest("654321"));

    assertThat(result).isInstanceOf(CheckInResult.CodeMismatch.class);
    verify(mapper).increaseCheckinFailCount(SCHEDULE_ID);
    verify(mapper, never()).markCheckin(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] (E-20) 이미 신고한 근무를 다시 신고하면 409 INVALID_STATE이고 checkinAt을 바꾸지 않는다")
  void alreadyCheckedInIsInvalidState() {
    givenApplication(ApplicationStatus.ACCEPTED);
    givenSchedule(schedule(TODAY, Attendance.PENDING, NOW.minusHours(1), CheckinType.SELF, 0));

    assertInvalidState(null);

    verify(mapper, never()).markCheckin(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] (E-20) 구인자가 이미 ATTENDED로 처리한 근무를 신고하면 409 INVALID_STATE다")
  void attendedScheduleIsInvalidState() {
    givenApplication(ApplicationStatus.ACCEPTED);
    givenSchedule(schedule(TODAY, Attendance.ATTENDED, null, null, 0));

    assertInvalidState(null);

    verify(mapper, never()).markCheckin(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] CANCELED 지원의 근무를 신고하면 409 INVALID_STATE이고 근무를 읽지 않는다")
  void canceledApplicationIsInvalidState() {
    givenApplication(ApplicationStatus.CANCELED);

    assertInvalidState(null);

    verify(mapper, never()).findScheduleByIdForUpdate(any());
    verify(mapper, never()).markCheckin(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] 잠근 뒤 다시 읽은 근무가 없으면 409 INVALID_STATE다")
  void missingScheduleAfterLockIsInvalidState() {
    givenApplication(ApplicationStatus.ACCEPTED);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID)).thenReturn(null);

    assertInvalidState(null);
  }

  @Test
  @DisplayName("[APP-04] 작업자가 아닌 회원이 신고하면 403 FORBIDDEN이고 지원과 근무를 잠그지 않는다")
  void notWorkerIsForbidden() {
    givenApplication(ApplicationStatus.ACCEPTED);

    assertThatThrownBy(() -> service.checkIn(SCHEDULE_ID, STRANGER_ID, new CheckInRequest(null)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).findByIdForUpdate(any());
    verify(mapper, never()).markCheckin(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-04] 어제 근무, CODE로 신고한 오늘 근무, ATTENDED인 오늘 근무를 구인자가 조회하면 각각 checkinCode가 null이다")
  void posterDoesNotSeeCodeOutsideItsWindow() {
    givenRow(ApplicationStatus.ACCEPTED);
    when(mapper.findSchedulesByApplication(APPLICATION_ID))
        .thenReturn(
            List.of(
                schedule(TODAY.minusDays(1), Attendance.PENDING, null, null, 0),
                schedule(TODAY, Attendance.PENDING, NOW, CheckinType.CODE, 0),
                schedule(TODAY, Attendance.ATTENDED, null, null, 0)));

    List<ScheduleItem> items = service.getSchedules(APPLICATION_ID, POSTER_ID);

    assertThat(items).extracting(ScheduleItem::checkinCode).containsOnlyNulls();
  }

  @Test
  @DisplayName("[APP-04] 오늘 PENDING이고 CODE가 아닌 근무는 구인자에게만 checkinCode를 보인다. SELF 신고 근무도 보인다")
  void posterSeesCodeInsideItsWindow() {
    givenRow(ApplicationStatus.ACCEPTED);
    when(mapper.findSchedulesByApplication(APPLICATION_ID))
        .thenReturn(
            List.of(
                schedule(TODAY, Attendance.PENDING, null, null, 0),
                schedule(TODAY, Attendance.PENDING, NOW, CheckinType.SELF, 0)));

    assertThat(service.getSchedules(APPLICATION_ID, POSTER_ID))
        .extracting(ScheduleItem::checkinCode)
        .containsExactly(CODE, CODE);
    assertThat(service.getSchedules(APPLICATION_ID, WORKER_ID))
        .extracting(ScheduleItem::checkinCode)
        .containsOnlyNulls();
  }

  @Test
  @DisplayName(
      "[APP-04] 오늘 PENDING이고 신고 전인 근무를 작업자가 조회하면 checkinAvailable과 codeInputAvailable이 true다. 실패가 한도에 이르면 codeInputAvailable만 false, 신고 뒤에는 둘 다 false, 구인자 조회는 둘 다 false다")
  void availabilityFlags() {
    givenRow(ApplicationStatus.ACCEPTED);
    when(mapper.findSchedulesByApplication(APPLICATION_ID))
        .thenReturn(
            List.of(
                schedule(TODAY, Attendance.PENDING, null, null, 0),
                schedule(TODAY, Attendance.PENDING, null, null, 4),
                schedule(TODAY, Attendance.PENDING, null, null, 5),
                schedule(TODAY, Attendance.PENDING, NOW, CheckinType.SELF, 0)));

    List<ScheduleItem> forWorker = service.getSchedules(APPLICATION_ID, WORKER_ID);
    List<ScheduleItem> forPoster = service.getSchedules(APPLICATION_ID, POSTER_ID);

    verify(mapper, org.mockito.Mockito.times(2)).findRowById(APPLICATION_ID, TODAY);
    assertThat(forWorker)
        .extracting(ScheduleItem::checkinAvailable)
        .containsExactly(true, true, true, false);
    assertThat(forWorker)
        .extracting(ScheduleItem::codeInputAvailable)
        .containsExactly(true, true, false, false);
    assertThat(forPoster).extracting(ScheduleItem::checkinAvailable).containsOnly(false);
    assertThat(forPoster).extracting(ScheduleItem::codeInputAvailable).containsOnly(false);
  }

  private void assertInvalidState(String code) {
    assertThatThrownBy(() -> service.checkIn(SCHEDULE_ID, WORKER_ID, new CheckInRequest(code)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }

  private void givenApplication(ApplicationStatus status) {
    when(mapper.findScheduleOwner(SCHEDULE_ID))
        .thenReturn(new ScheduleOwner(APPLICATION_ID, JOB_ID, WORKER_ID));
    JobPost post = mock(JobPost.class);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(post);
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "status", status);
    when(mapper.findByIdForUpdate(APPLICATION_ID)).thenReturn(application);
    when(mapper.markCheckin(any(), any(), any())).thenReturn(1);
  }

  private void givenSchedule(WorkSchedule schedule) {
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID)).thenReturn(schedule);
    when(mapper.findSchedulesByApplication(APPLICATION_ID)).thenReturn(List.of(schedule));
  }

  private void givenRow(ApplicationStatus status) {
    when(mapper.findRowById(any(), any())).thenReturn(row(status));
  }

  private static WorkSchedule schedule(
      LocalDate workDate,
      Attendance attendance,
      LocalDateTime checkinAt,
      CheckinType checkinType,
      int failCount) {
    return new WorkSchedule(
        SCHEDULE_ID,
        APPLICATION_ID,
        WORKER_ID,
        workDate,
        attendance,
        null,
        attendance == Attendance.PENDING ? null : CheckedBy.POSTER,
        LocalTime.of(8, 0),
        checkinAt,
        checkinType,
        CODE,
        failCount);
  }

  private static ApplicationRow row(ApplicationStatus status) {
    return new ApplicationRow(
        APPLICATION_ID,
        status,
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
        TODAY,
        TODAY,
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
        false);
  }
}
