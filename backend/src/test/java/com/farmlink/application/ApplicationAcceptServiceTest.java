package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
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
import com.farmlink.support.MemberLockAnswer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationAcceptServiceTest {

  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final List<LocalDate> WORK_DATES =
      List.of(LocalDate.of(2031, 4, 4), LocalDate.of(2031, 4, 5));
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

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"HIDDEN", "COMPLETED", "CANCELED"})
  @DisplayName("[APP-02] HIDDEN·COMPLETED·CANCELED 공고의 지원을 수락하면 409 INVALID_STATE다")
  void notAcceptableJobStatus(JobStatus jobStatus) {
    given(jobStatus, TODAY.plusDays(3), 3, 0, ApplicationStatus.APPLIED, MemberStatus.ACTIVE);

    assertInvalidState(ErrorCode.INVALID_STATE);
  }

  @Test
  @DisplayName("[APP-02] 정원 미달인데 CLOSED인 공고의 지원을 수락하면 409 INVALID_STATE다 (검사 5)")
  void closedWithoutFullHeadcount() {
    given(
        JobStatus.CLOSED, TODAY.plusDays(3), 3, 1, ApplicationStatus.APPLIED, MemberStatus.ACTIVE);

    assertInvalidState(ErrorCode.INVALID_STATE);
  }

  @Test
  @DisplayName(
      "[APP-02] 첫 작업일이 오늘이고 정원이 찬 CLOSED 공고를 수락하면 HEADCOUNT_FULL이 아니라 INVALID_STATE다 (검사 3이 4보다 앞)")
  void dateCheckPrecedesHeadcountCheck() {
    given(JobStatus.CLOSED, TODAY, 3, 3, ApplicationStatus.APPLIED, MemberStatus.ACTIVE);

    assertInvalidState(ErrorCode.INVALID_STATE);
  }

  @Test
  @DisplayName("[APP-02] 정원이 찬 공고를 수락하면 HEADCOUNT_FULL이다 (검사 4)")
  void headcountFull() {
    given(
        JobStatus.CLOSED, TODAY.plusDays(3), 3, 3, ApplicationStatus.APPLIED, MemberStatus.ACTIVE);

    assertInvalidState(ErrorCode.HEADCOUNT_FULL);
  }

  @ParameterizedTest
  @EnumSource(
      value = ApplicationStatus.class,
      names = {"CANCELED", "REJECTED"})
  @DisplayName("[APP-02] CANCELED·REJECTED 지원을 수락하면 409 INVALID_STATE다 (검사 6)")
  void notAppliedApplication(ApplicationStatus status) {
    given(JobStatus.OPEN, TODAY.plusDays(3), 3, 0, status, MemberStatus.ACTIVE);

    assertInvalidState(ErrorCode.INVALID_STATE);
  }

  @ParameterizedTest
  @EnumSource(
      value = MemberStatus.class,
      names = {"SUSPENDED", "WITHDRAWN"})
  @DisplayName(
      "[APP-02] (E-15) 잠근 뒤 읽은 지원자가 SUSPENDED·WITHDRAWN이면 409 INVALID_STATE이고 정원과 근무를 바꾸지 않는다")
  void applicantNotActive(MemberStatus applicantStatus) {
    given(JobStatus.OPEN, TODAY.plusDays(3), 3, 0, ApplicationStatus.APPLIED, applicantStatus);

    assertInvalidState(ErrorCode.INVALID_STATE);
    verify(jobService, never()).increaseAccepted(any(), any());
  }

  @Test
  @DisplayName(
      "[APP-02] 정원이 찬 공고에서 정지로 취소된 지원을 수락하면 INVALID_STATE가 아니라 HEADCOUNT_FULL이다 (검사 4가 6·7보다 앞)")
  void headcountFullBeforeSuspendedApplicant() {
    given(
        JobStatus.CLOSED,
        TODAY.plusDays(3),
        3,
        3,
        ApplicationStatus.CANCELED,
        MemberStatus.SUSPENDED);

    assertInvalidState(ErrorCode.HEADCOUNT_FULL);
  }

  @Test
  @DisplayName(
      "[APP-02] 수락은 job_post, 지원자·구인자 member FOR SHARE, 지원 FOR UPDATE, 근무 INSERT, increaseAccepted 순서로 호출한다")
  void acceptLocksInOrder() {
    given(JobStatus.OPEN, TODAY.plusDays(3), 3, 0, ApplicationStatus.APPLIED, MemberStatus.ACTIVE);

    when(mapper.findRowById(eq(APPLICATION_ID), any())).thenReturn(row(ApplicationStatus.ACCEPTED));
    service.accept(APPLICATION_ID, POSTER_ID);

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(jobService).lockOwnedForUpdate(JOB_ID, POSTER_ID);
    order.verify(memberService).lockForShare(List.of(WORKER_ID, POSTER_ID), WORKER_ID);
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
    order.verify(mapper).insertSchedules(any(), any(), any());
    order.verify(jobService).increaseAccepted(any(), eq(WORK_DATES));
    verify(jobService).lockOwnedForUpdate(any(), any());
    verify(memberService).lockForShare(any(), any());
    verify(mapper).findByIdForUpdate(any());
  }

  @Test
  @DisplayName("[APP-02] 수락하면 고정 시계의 시각으로 지원을 수락 처리한다")
  void acceptRecordsFixedClockTime() {
    given(JobStatus.OPEN, TODAY.plusDays(3), 3, 0, ApplicationStatus.APPLIED, MemberStatus.ACTIVE);
    when(mapper.findRowById(eq(APPLICATION_ID), any())).thenReturn(row(ApplicationStatus.ACCEPTED));

    service.accept(APPLICATION_ID, POSTER_ID);

    verify(mapper).accept(APPLICATION_ID, LocalDateTime.of(2031, 4, 1, 12, 0));
  }

  @Test
  @DisplayName("[APP-02] 수락이 바꾼 행이 없으면 예외를 던지고 수락 인원을 올리지 않는다")
  void unchangedRowFails() {
    given(JobStatus.OPEN, TODAY.plusDays(3), 3, 0, ApplicationStatus.APPLIED, MemberStatus.ACTIVE);
    when(mapper.findRowById(eq(APPLICATION_ID), any())).thenReturn(row(ApplicationStatus.ACCEPTED));
    when(mapper.accept(any(), any())).thenReturn(0);

    assertThatThrownBy(() -> service.accept(APPLICATION_ID, POSTER_ID))
        .isInstanceOf(IllegalStateException.class);
    verify(jobService, never()).increaseAccepted(any(), any());
  }

  @Test
  @DisplayName("[APP-02] 구인자가 아닌 회원이 수락하면 403 FORBIDDEN이고 근무와 정원을 바꾸지 않는다")
  void notPosterIsForbidden() {
    long stranger = 99L;
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "jobPostId", JOB_ID);
    ReflectionTestUtils.setField(application, "applicantId", WORKER_ID);
    when(mapper.findById(APPLICATION_ID)).thenReturn(application);
    when(jobService.lockOwnedForUpdate(JOB_ID, stranger))
        .thenThrow(new BusinessException(ErrorCode.FORBIDDEN));

    assertThatThrownBy(() -> service.accept(APPLICATION_ID, stranger))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).insertSchedules(any(), any(), any());
    verify(mapper, never()).accept(any(), any());
    verify(jobService, never()).increaseAccepted(any(), any());
  }

  private void assertInvalidState(ErrorCode expected) {
    assertThatThrownBy(() -> service.accept(APPLICATION_ID, POSTER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    verify(mapper, never()).insertSchedules(any(), any(), any());
    verify(mapper, never()).accept(any(), any());
  }

  private void given(
      JobStatus jobStatus,
      LocalDate firstWorkDate,
      int headcount,
      int acceptedCount,
      ApplicationStatus applicationStatus,
      MemberStatus applicantStatus) {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "jobPostId", JOB_ID);
    ReflectionTestUtils.setField(application, "applicantId", WORKER_ID);
    ReflectionTestUtils.setField(application, "status", applicationStatus);
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", JOB_ID);
    ReflectionTestUtils.setField(post, "posterId", POSTER_ID);
    ReflectionTestUtils.setField(post, "status", jobStatus);
    ReflectionTestUtils.setField(post, "firstWorkDate", firstWorkDate);
    ReflectionTestUtils.setField(post, "headcount", headcount);
    when(mapper.findWorkDates(APPLICATION_ID)).thenReturn(WORK_DATES);
    when(jobService.findFullDates(post, WORK_DATES))
        .thenReturn(acceptedCount >= headcount ? WORK_DATES : List.of());
    when(mapper.findById(APPLICATION_ID)).thenReturn(application);
    when(mapper.findByIdForUpdate(APPLICATION_ID)).thenReturn(application);
    when(jobService.lockOwnedForUpdate(JOB_ID, POSTER_ID)).thenReturn(post);
    when(mapper.accept(any(), any())).thenReturn(1);
    when(memberService.lockForShare(eq(List.of(WORKER_ID, POSTER_ID)), any()))
        .thenAnswer(
            MemberLockAnswer.lockedAs(
                new MemberLock(WORKER_ID, MemberType.USER, applicantStatus),
                new MemberLock(POSTER_ID, MemberType.USER, MemberStatus.ACTIVE)));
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
        false);
  }
}
