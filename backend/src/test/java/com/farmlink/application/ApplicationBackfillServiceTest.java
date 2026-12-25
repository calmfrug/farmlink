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

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.WaitingApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

class ApplicationBackfillServiceTest {

  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final List<LocalDate> DATES = List.of(LocalDate.of(2031, 4, 3));

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final NotificationService notificationService = mock(NotificationService.class);
  private final ApplicationBackfillService service =
      new ApplicationBackfillService(mapper, jobService, memberService, notificationService);
  private final JobPost job = mock(JobPost.class);

  @Test
  @DisplayName("[APP-05] 지원자가 ACTIVE여도 재확인 때 지원이 APPLIED가 아니면 근무를 만들지 않고 수락하지 않고 알리지 않는다")
  void skipsCandidateNoLongerApplied() {
    when(job.getFirstWorkDate()).thenReturn(LocalDate.of(2031, 4, 3));
    JobApplication canceled = new JobApplication();
    ReflectionTestUtils.setField(canceled, "status", ApplicationStatus.CANCELED);
    when(mapper.findByIdForUpdate(1L)).thenReturn(canceled);
    when(memberService.lockMixed(List.of(), List.of(11L)))
        .thenReturn(List.of(new MemberLock(11L, MemberType.USER, MemberStatus.ACTIVE)));

    int accepted = service.acceptWaiting(job, List.of(new WaitingApplication(1L, 11L)), TODAY, NOW);

    assertThat(accepted).isZero();
    verify(mapper, never()).insertSchedules(any(), any(), any());
    verify(mapper, never()).accept(any(), any());
    verify(notificationService, never()).notify(any(), any(), any(), any(), any());
    verify(notificationService, never()).notify(any(), any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-05] 후보의 지원자가 ACTIVE가 아니면 오류 없이 건너뛰고 다음 후보를 수락한다")
  void skipsInactiveApplicant() {
    when(job.getId()).thenReturn(JOB_ID);
    when(job.getPosterId()).thenReturn(POSTER_ID);
    when(job.getTitle()).thenReturn("공고");
    when(job.getFirstWorkDate()).thenReturn(LocalDate.of(2031, 4, 3));
    when(mapper.findWorkDates(any())).thenReturn(DATES);
    when(mapper.findByIdForUpdate(any())).thenReturn(applied());
    when(jobService.findFullDates(job, DATES)).thenReturn(List.of());
    when(memberService.lockMixed(List.of(), List.of(11L)))
        .thenReturn(List.of(new MemberLock(11L, MemberType.USER, MemberStatus.SUSPENDED)));
    when(memberService.lockMixed(List.of(), List.of(12L)))
        .thenReturn(List.of(new MemberLock(12L, MemberType.USER, MemberStatus.ACTIVE)));
    when(mapper.accept(2L, NOW)).thenReturn(1);

    int accepted =
        service.acceptWaiting(
            job,
            List.of(new WaitingApplication(1L, 11L), new WaitingApplication(2L, 12L)),
            TODAY,
            NOW);

    assertThat(accepted).isEqualTo(1);
    verify(mapper, never()).accept(eq(1L), any());
    verify(mapper).accept(2L, NOW);
    verify(notificationService)
        .notify(12L, NotificationType.BACKFILL_ACCEPTED_TO_WORKER, JOB_ID, 2L, "공고");
    verify(notificationService)
        .notify(
            POSTER_ID,
            NotificationType.BACKFILL_ACCEPTED_TO_POSTER,
            JOB_ID,
            null,
            "공고",
            Map.of("count", "1"));
  }

  @Test
  @DisplayName("[APP-05] 후보 하나는 member FOR SHARE 뒤 지원 FOR UPDATE 순서로 잠그고 근무를 넣는다")
  void locksMemberBeforeApplication() {
    when(job.getFirstWorkDate()).thenReturn(LocalDate.of(2031, 4, 3));
    when(mapper.findWorkDates(any())).thenReturn(DATES);
    when(mapper.findByIdForUpdate(any())).thenReturn(applied());
    when(jobService.findFullDates(job, DATES)).thenReturn(List.of());
    when(memberService.lockMixed(List.of(), List.of(11L)))
        .thenReturn(List.of(new MemberLock(11L, MemberType.USER, MemberStatus.ACTIVE)));
    when(mapper.accept(1L, NOW)).thenReturn(1);

    service.acceptWaiting(job, List.of(new WaitingApplication(1L, 11L)), TODAY, NOW);

    InOrder order = inOrder(memberService, mapper);
    order.verify(memberService).lockMixed(List.of(), List.of(11L));
    order.verify(mapper).findByIdForUpdate(1L);
    order.verify(mapper).insertSchedules(eq(1L), eq(11L), any());
  }

  @Test
  @DisplayName("[APP-05] 후보의 수락이 바꾼 행이 없으면 예외를 던지고 수락 인원을 올리지 않는다")
  void unchangedRowFails() {
    when(job.getFirstWorkDate()).thenReturn(LocalDate.of(2031, 4, 3));
    when(mapper.findWorkDates(any())).thenReturn(DATES);
    when(mapper.findByIdForUpdate(any())).thenReturn(applied());
    when(jobService.findFullDates(job, DATES)).thenReturn(List.of());
    when(memberService.lockMixed(List.of(), List.of(11L)))
        .thenReturn(List.of(new MemberLock(11L, MemberType.USER, MemberStatus.ACTIVE)));
    when(mapper.accept(1L, NOW)).thenReturn(0);

    assertThatThrownBy(
            () -> service.acceptWaiting(job, List.of(new WaitingApplication(1L, 11L)), TODAY, NOW))
        .isInstanceOf(IllegalStateException.class);
    verify(jobService, never()).increaseAccepted(any(), any());
  }

  private static JobApplication applied() {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "status", ApplicationStatus.APPLIED);
    return application;
  }
}
