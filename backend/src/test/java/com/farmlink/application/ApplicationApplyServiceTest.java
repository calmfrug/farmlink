package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.dto.ApplyRequest;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.dto.Viewer;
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
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationApplyServiceTest {

  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final List<LocalDate> WORK_DATES =
      List.of(LocalDate.of(2031, 4, 3), LocalDate.of(2031, 4, 4));
  private static final ApplyRequest REQUEST = new ApplyRequest(WORK_DATES);

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final MemberBlockPolicy blockPolicy = mock(MemberBlockPolicy.class);
  private final ApplicationService service =
      new ApplicationService(
          mapper,
          jobService,
          memberService,
          mock(SettlementService.class),
          mock(NotificationService.class),
          mock(ApplicationBackfillService.class),
          new StaticListableBeanFactory(Map.of("blockPolicy", blockPolicy))
              .getBeanProvider(MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          TransactionOperations.withoutTransaction(),
          CLOCK);

  @Test
  @DisplayName("[APP-01] 잠근 뒤 읽은 지원자 상태가 SUSPENDED면 409 INVALID_STATE이고 지원을 넣지 않는다 (검사 2)")
  void suspendedApplicantAfterLock() {
    givenJob(POSTER_ID, JobStatus.OPEN, TODAY.plusDays(2));
    givenMembers(MemberStatus.SUSPENDED);

    assertInvalidState();

    verify(mapper, never()).insert(any());
    verifyNoInteractions(blockPolicy);
  }

  @Test
  @DisplayName("[APP-01] 볼 수 없는 공고에 잠근 뒤 SUSPENDED인 지원자가 지원하면 404 NOT_FOUND다 (검사 1이 2보다 앞)")
  void notViewableBeforeSuspendedApplicant() {
    givenJob(POSTER_ID, JobStatus.HIDDEN, TODAY.plusDays(2));
    givenMembers(MemberStatus.SUSPENDED);
    doThrow(new BusinessException(ErrorCode.NOT_FOUND))
        .when(jobService)
        .requireViewable(JOB_ID, new Viewer(WORKER_ID, false));

    assertThatThrownBy(() -> service.apply(JOB_ID, WORKER_ID, REQUEST))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName(
      "[APP-01] 볼 수 있는 공고에 잘못된 workDates를 보내면 SUSPENDED인 지원자여도 400 INVALID_INPUT이다 (검사 1이 2보다 앞)")
  void invalidWorkDatesBeforeSuspendedApplicant() {
    givenJob(POSTER_ID, JobStatus.OPEN, TODAY.plusDays(2));
    givenMembers(MemberStatus.SUSPENDED);
    when(jobService.requireWorkDatesOf(JOB_ID, WORK_DATES))
        .thenThrow(new BusinessException(ErrorCode.INVALID_INPUT));

    assertThatThrownBy(() -> service.apply(JOB_ID, WORKER_ID, REQUEST))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_INPUT));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[APP-01] 지원은 job_post, 지원자·구인자 member FOR SHARE, member_block, 지원 INSERT 순서로 호출한다")
  void applyLocksInOrder() {
    givenJob(POSTER_ID, JobStatus.OPEN, TODAY.plusDays(2));
    givenMembers(MemberStatus.ACTIVE);

    when(mapper.findRowById(any(), any())).thenReturn(row(ApplicationStatus.APPLIED));
    service.apply(JOB_ID, WORKER_ID, REQUEST);

    InOrder order = inOrder(jobService, memberService, blockPolicy, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(List.of(WORKER_ID, POSTER_ID), WORKER_ID);
    order.verify(blockPolicy).isBlocked(WORKER_ID, POSTER_ID);
    order.verify(mapper).insert(any());
    order.verify(mapper).insertDates(any(), eq(WORK_DATES));
    verify(jobService).lockForUpdate(any(Long.class));
    verify(memberService).lockForShare(any(), any());
  }

  @Test
  @DisplayName("[APP-01] 본인 공고이면서 첫 작업일이 오늘이면 409 INVALID_STATE이고 검사 3에서 멈춘다 (순서)")
  void ownJobStopsAtCheck3() {
    givenJob(WORKER_ID, JobStatus.CLOSED, TODAY);
    givenMembers(MemberStatus.ACTIVE);

    assertInvalidState();

    verifyNoInteractions(blockPolicy);
    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[APP-01] 차단이라고 답하는 MemberBlockPolicy 대역이면 409 BLOCKED이다 (검사 6)")
  void blockedByPolicy() {
    givenJob(POSTER_ID, JobStatus.OPEN, TODAY.plusDays(2));
    givenMembers(MemberStatus.ACTIVE);
    when(blockPolicy.isBlocked(WORKER_ID, POSTER_ID)).thenReturn(true);

    assertThatThrownBy(() -> service.apply(JOB_ID, WORKER_ID, REQUEST))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.BLOCKED));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[APP-01] 차단 대역과 진행 중 지원이 함께 있으면 409 BLOCKED이다 (검사 6이 7보다 앞)")
  void blockedBeforeDuplicate() {
    givenJob(POSTER_ID, JobStatus.OPEN, TODAY.plusDays(2));
    givenMembers(MemberStatus.ACTIVE);
    when(blockPolicy.isBlocked(WORKER_ID, POSTER_ID)).thenReturn(true);
    when(mapper.existsActive(JOB_ID, WORKER_ID)).thenReturn(true);

    assertThatThrownBy(() -> service.apply(JOB_ID, WORKER_ID, REQUEST))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.BLOCKED));
  }

  @Test
  @DisplayName("[APP-01] 지원하면 고정 시계의 시각을 지원 시각으로 넣는다")
  void applyRecordsFixedClockTime() {
    givenJob(POSTER_ID, JobStatus.OPEN, TODAY.plusDays(2));
    givenMembers(MemberStatus.ACTIVE);
    when(mapper.findRowById(any(), any())).thenReturn(row(ApplicationStatus.APPLIED));

    service.apply(JOB_ID, WORKER_ID, REQUEST);

    ArgumentCaptor<JobApplication> inserted = ArgumentCaptor.forClass(JobApplication.class);
    verify(mapper).insert(inserted.capture());
    assertThat(inserted.getValue().getAppliedAt()).isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0));
  }

  private void assertInvalidState() {
    assertThatThrownBy(() -> service.apply(JOB_ID, WORKER_ID, REQUEST))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }

  private void givenJob(long posterId, JobStatus status, LocalDate firstWorkDate) {
    JobPost post = mock(JobPost.class);
    when(post.getId()).thenReturn(JOB_ID);
    when(post.getPosterId()).thenReturn(posterId);
    when(post.getStatus()).thenReturn(status);
    when(post.getFirstWorkDate()).thenReturn(firstWorkDate);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(post);
    when(jobService.requireWorkDatesOf(JOB_ID, WORK_DATES)).thenReturn(WORK_DATES);
    when(jobService.requireViewable(JOB_ID, new Viewer(WORKER_ID, false)))
        .thenReturn(new JobView(JOB_ID, posterId, status, firstWorkDate, firstWorkDate));
  }

  private void givenMembers(MemberStatus workerStatus) {
    when(memberService.lockForShare(any(), any()))
        .thenAnswer(
            MemberLockAnswer.lockedAs(
                new MemberLock(POSTER_ID, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(WORKER_ID, MemberType.USER, workerStatus)));
  }

  private static ApplicationRow row(ApplicationStatus status) {
    return new ApplicationRow(
        APPLICATION_ID,
        status,
        null,
        LocalDateTime.of(2031, 3, 25, 9, 0),
        null,
        null,
        null,
        null,
        null,
        null,
        JOB_ID,
        "공고",
        JobStatus.OPEN,
        LocalDate.of(2031, 4, 1),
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
