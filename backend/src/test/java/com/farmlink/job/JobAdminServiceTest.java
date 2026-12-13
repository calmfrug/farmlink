package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.OfferCheckers;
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
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class JobAdminServiceTest {

  private static final long JOB_ID = 5L;
  private static final long ADMIN_ID = 1L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  private final JobMapper mapper = mock(JobMapper.class);
  private final JobService service =
      new JobService(
          mapper,
          null,
          null,
          mock(JobDetailConverter.class),
          new StaticListableBeanFactory().getBeanProvider(ApplicationActivityChecker.class),
          OfferCheckers.none(),
          null,
          null,
          mock(NotificationService.class),
          CLOCK);

  @Test
  @DisplayName("[JOB-04] PENDING 공고를 승인하면 OPEN과 고정 Clock 시각으로 상태를 바꾼다")
  void approveUpdatesToOpen() {
    when(mapper.findForUpdate(JOB_ID))
        .thenReturn(view(JobStatus.PENDING, LocalDate.of(2031, 4, 10)));

    when(mapper.findViewRow(JOB_ID)).thenReturn(viewRow());
    when(mapper.findDetailRow(eq(JOB_ID), any())).thenReturn(mock(JobDetailRow.class));
    when(mapper.findWorkDates(JOB_ID)).thenReturn(List.of(LocalDate.of(2031, 4, 10)));

    service.approve(JOB_ID, ADMIN_ID);

    verify(mapper).updateStatus(JOB_ID, JobStatus.OPEN, null, NOW);
  }

  @Test
  @DisplayName("[JOB-04] PENDING 공고를 반려하면 REJECTED, 사유, 고정 Clock 시각으로 상태를 바꾼다")
  void rejectUpdatesToRejected() {
    when(mapper.findForUpdate(JOB_ID))
        .thenReturn(view(JobStatus.PENDING, LocalDate.of(2031, 4, 1)));

    when(mapper.findViewRow(JOB_ID)).thenReturn(viewRow());
    when(mapper.findDetailRow(eq(JOB_ID), any())).thenReturn(mock(JobDetailRow.class));
    when(mapper.findWorkDates(JOB_ID)).thenReturn(List.of(LocalDate.of(2031, 4, 10)));

    service.reject(JOB_ID, new ReasonRequest("사진 부족"), ADMIN_ID);

    verify(mapper).updateStatus(JOB_ID, JobStatus.REJECTED, "사진 부족", NOW);
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"OPEN", "REJECTED", "CANCELED"})
  @DisplayName("[JOB-04] OPEN·REJECTED·CANCELED 공고를 승인하면 409 INVALID_STATE이고 상태를 바꾸지 않는다")
  void approveRejectsNonPending(JobStatus status) {
    when(mapper.findForUpdate(JOB_ID)).thenReturn(view(status, LocalDate.of(2031, 4, 10)));

    assertThatThrownBy(() -> service.approve(JOB_ID, ADMIN_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    verify(mapper, never()).updateStatus(any(), any(), any(), any());
  }

  @Test
  @DisplayName("[JOB-04] OPEN 공고를 반려하면 409 INVALID_STATE이고 상태를 바꾸지 않는다")
  void rejectRejectsOpen() {
    when(mapper.findForUpdate(JOB_ID)).thenReturn(view(JobStatus.OPEN, LocalDate.of(2031, 4, 10)));

    assertThatThrownBy(() -> service.reject(JOB_ID, new ReasonRequest("사진 부족"), ADMIN_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    verify(mapper, never()).updateStatus(any(), any(), any(), any());
  }

  private static JobViewRow viewRow() {
    LocalDate first = LocalDate.of(2031, 4, 10);
    return new JobViewRow(JOB_ID, 7L, JobStatus.PENDING, first, first, MemberStatus.ACTIVE);
  }

  private static JobView view(JobStatus status, LocalDate first) {
    return new JobView(JOB_ID, 7L, status, first, first);
  }
}
