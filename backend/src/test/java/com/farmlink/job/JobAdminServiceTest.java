package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobCanceledEvent;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.DateSlot;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.OfferCheckers;
import com.farmlink.support.ReportCheckers;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;

class JobAdminServiceTest {

  private static final long JOB_ID = 5L;
  private static final long ADMIN_ID = 1L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  private final JobMapper mapper = mock(JobMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
  private final NotificationService notificationService = mock(NotificationService.class);
  private final JobService service =
      new JobService(
          mapper,
          null,
          memberService,
          null,
          mock(JobDetailConverter.class),
          new StaticListableBeanFactory().getBeanProvider(ApplicationActivityChecker.class),
          OfferCheckers.none(),
          ReportCheckers.none(),
          null,
          publisher,
          notificationService,
          CLOCK);

  @Test
  @DisplayName(
      "[JOB-04] job_post FOR UPDATE가 처리 관리자 member FOR SHARE보다 먼저이고 이어서 상태 변경, hidden 이벤트, 알림 순서다")
  void locksJobBeforeAdminMember() {
    when(mapper.findForUpdate(JOB_ID)).thenReturn(view(JobStatus.OPEN, LocalDate.of(2031, 4, 10)));
    when(mapper.findTitle(JOB_ID)).thenReturn("사과 수확");
    stubDetail();

    service.hide(JOB_ID, new ReasonRequest("사진 부족"), ADMIN_ID);

    InOrder order = inOrder(memberService, mapper, publisher, notificationService);
    order.verify(mapper).findForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(List.of(ADMIN_ID), ADMIN_ID);
    order.verify(mapper).hidePost(JOB_ID, "사진 부족", ADMIN_ID, NOW);
    order.verify(publisher).publishEvent(new JobCanceledEvent(JOB_ID, NOW, "사진 부족", true));
    order
        .verify(notificationService)
        .notify(7L, NotificationType.JOB_HIDDEN, JOB_ID, null, "사과 수확");
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"COMPLETED", "CANCELED", "HIDDEN"})
  @DisplayName("[JOB-04] COMPLETED·CANCELED·HIDDEN 공고를 내리면 409 INVALID_STATE이고 상태를 바꾸지 않는다")
  void rejectsNonRecruiting(JobStatus status) {
    when(mapper.findForUpdate(JOB_ID)).thenReturn(view(status, LocalDate.of(2031, 4, 10)));

    assertInvalidState();

    verify(mapper, never()).hidePost(any(), any(), any(), any());
    verify(publisher, never()).publishEvent(any(Object.class));
  }

  @Test
  @DisplayName("[JOB-04] 마지막 작업일이 어제인 OPEN 공고를 내리면 409 INVALID_STATE이고 상태를 바꾸지 않는다")
  void rejectsAfterLastWorkDate() {
    when(mapper.findForUpdate(JOB_ID)).thenReturn(view(JobStatus.OPEN, LocalDate.of(2031, 3, 31)));

    assertInvalidState();

    verify(mapper, never()).hidePost(any(), any(), any(), any());
  }

  @Test
  @DisplayName("[JOB-04] 없는 공고를 내리면 404 NOT_FOUND다")
  void rejectsUnknownJob() {
    assertThatThrownBy(() -> service.hide(JOB_ID, new ReasonRequest("사진 부족"), ADMIN_ID))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  private void assertInvalidState() {
    assertThatThrownBy(() -> service.hide(JOB_ID, new ReasonRequest("사진 부족"), ADMIN_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }

  private void stubDetail() {
    when(mapper.findViewRow(JOB_ID)).thenReturn(viewRow());
    when(mapper.findDetailRow(eq(JOB_ID), any())).thenReturn(mock(JobDetailRow.class));
    when(mapper.findWorkDates(JOB_ID)).thenReturn(List.of(LocalDate.of(2031, 4, 10)));
    when(mapper.findDateSlots(JOB_ID))
        .thenReturn(List.of(new DateSlot(LocalDate.of(2031, 4, 10), 0, 1)));
  }

  private static JobViewRow viewRow() {
    LocalDate first = LocalDate.of(2031, 4, 10);
    return new JobViewRow(JOB_ID, 7L, JobStatus.OPEN, first, first, MemberStatus.ACTIVE, null);
  }

  private static JobView view(JobStatus status, LocalDate last) {
    return new JobView(JOB_ID, 7L, status, last, last);
  }
}
