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
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationRejectServiceTest {

  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final ApplicationService service =
      new ApplicationService(
          mapper,
          jobService,
          mock(MemberService.class),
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
      value = ApplicationStatus.class,
      names = {"CANCELED", "REJECTED"})
  @DisplayName("[APP-02] CANCELED·REJECTED 지원을 거절하면 409 INVALID_STATE이고 갱신하지 않는다")
  void notAppliedIsInvalidState(ApplicationStatus status) {
    givenApplication(status);

    assertThatThrownBy(() -> service.reject(APPLICATION_ID, POSTER_ID, null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    InOrder order = inOrder(jobService, mapper);
    order.verify(jobService).lockOwnedForUpdate(JOB_ID, POSTER_ID);
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
    verify(mapper, never()).reject(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-02] APPLIED 지원을 거절하면 고정 시계의 시각과 사유로 갱신한다")
  void rejectsWithFixedClock() {
    givenApplication(ApplicationStatus.APPLIED);

    service.reject(APPLICATION_ID, POSTER_ID, "자격이 맞지 않습니다.");

    InOrder order = inOrder(jobService, mapper);
    order.verify(jobService).lockOwnedForUpdate(JOB_ID, POSTER_ID);
    order.verify(mapper).findByIdForUpdate(APPLICATION_ID);
    order
        .verify(mapper)
        .reject(APPLICATION_ID, LocalDateTime.of(2031, 4, 1, 12, 0, 0), "자격이 맞지 않습니다.");
  }

  @Test
  @DisplayName("[APP-02] 거절이 바꾼 행이 없으면 예외를 던져 되돌린다")
  void unchangedRowFails() {
    givenApplication(ApplicationStatus.APPLIED);
    when(mapper.reject(any(), any(), any())).thenReturn(0);

    assertThatThrownBy(() -> service.reject(APPLICATION_ID, POSTER_ID, null))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("[APP-02] 구인자가 아닌 회원이 거절하면 403 FORBIDDEN이고 갱신하지 않는다")
  void notPosterIsForbidden() {
    long stranger = 99L;
    givenApplication(ApplicationStatus.APPLIED);
    when(jobService.lockOwnedForUpdate(JOB_ID, stranger))
        .thenThrow(new BusinessException(ErrorCode.FORBIDDEN));

    assertThatThrownBy(() -> service.reject(APPLICATION_ID, stranger, null))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).reject(any(), any(), any());
  }

  private void givenApplication(ApplicationStatus status) {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "jobPostId", JOB_ID);
    ReflectionTestUtils.setField(application, "applicantId", WORKER_ID);
    ReflectionTestUtils.setField(application, "status", status);
    JobPost post = mock(JobPost.class);
    when(mapper.findById(APPLICATION_ID)).thenReturn(application);
    when(mapper.findByIdForUpdate(APPLICATION_ID)).thenReturn(application);
    when(jobService.lockOwnedForUpdate(JOB_ID, POSTER_ID)).thenReturn(post);
    when(mapper.reject(any(), any(), any())).thenReturn(1);
    when(mapper.findRowById(eq(APPLICATION_ID), any()))
        .thenReturn(
            new ApplicationRow(
                APPLICATION_ID,
                ApplicationStatus.REJECTED,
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
                false));
  }
}
