package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobCanceledEvent;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.JobCancelRequest;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.OfferCheckers;
import com.farmlink.support.ReportCheckers;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;

class JobCancelServiceTest {

  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final String REASON = "비가 와서 취소합니다.";
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final JobMapper mapper = mock(JobMapper.class);
  private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
  private final JobPost post = mock(JobPost.class);

  private JobService service;

  @BeforeEach
  void setUp() {
    service =
        spy(
            new JobService(
                mapper,
                null,
                null,
                null,
                mock(JobDetailConverter.class),
                new StaticListableBeanFactory()
                    .getBeanProvider(com.farmlink.job.service.ApplicationActivityChecker.class),
                OfferCheckers.none(),
                ReportCheckers.none(),
                null,
                publisher,
                mock(NotificationService.class),
                CLOCK));
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(mapper.findPostForUpdate(JOB_ID)).thenReturn(post);
  }

  @Test
  @DisplayName("[JOB-05] 정원이 찬 CLOSED 공고(오늘 < 첫 작업일)를 취소하면 CANCELED로 바꾸고 이벤트를 발행한다")
  void closedJobIsCanceledAndPublishes() {
    when(post.getStatus()).thenReturn(JobStatus.CLOSED);
    when(post.getFirstWorkDate()).thenReturn(TODAY.plusDays(1));
    when(post.getLastWorkDate()).thenReturn(TODAY.plusDays(2));
    JobDetail detail = mock(JobDetail.class);
    doReturn(detail).when(service).get(JOB_ID, POSTER_ID, false);

    JobDetail result = service.cancel(JOB_ID, POSTER_ID, new JobCancelRequest(REASON));

    assertThat(result).isSameAs(detail);
    InOrder order = inOrder(mapper, publisher);
    order.verify(mapper).cancelPost(JOB_ID, REASON, NOW);
    order.verify(publisher).publishEvent(new JobCanceledEvent(JOB_ID, NOW, REASON, false));
    verify(mapper, never()).hidePost(any(), any(), any(), any());
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"OPEN", "CLOSED"})
  @DisplayName("[JOB-05] (E-16) 마지막 작업일이 어제인 OPEN·CLOSED 공고를 취소하면 409 INVALID_STATE이고 아무것도 바꾸지 않는다")
  void lastWorkDateYesterdayIsConflict(JobStatus status) {
    when(post.getStatus()).thenReturn(status);
    when(post.getLastWorkDate()).thenReturn(TODAY.minusDays(1));

    assertInvalidState();

    verify(mapper, never()).cancelPost(any(), any(), any());
    verify(publisher, never()).publishEvent(any(Object.class));
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"HIDDEN", "COMPLETED", "CANCELED"})
  @DisplayName("[JOB-05] HIDDEN·COMPLETED·CANCELED 공고를 취소하면 409 INVALID_STATE다")
  void nonCancelableStatusIsConflict(JobStatus status) {
    when(post.getStatus()).thenReturn(status);
    when(post.getLastWorkDate()).thenReturn(TODAY.plusDays(3));

    assertInvalidState();

    verify(mapper, never()).cancelPost(any(), any(), any());
    verify(publisher, never()).publishEvent(any(Object.class));
  }

  @Test
  @DisplayName("[JOB-05] 구인자가 아닌 회원이 조회할 수 있는 공고를 취소하면 403 FORBIDDEN이고 아무것도 바꾸지 않는다")
  void strangerIsForbidden() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(
            new JobViewRow(
                JOB_ID,
                POSTER_ID,
                JobStatus.OPEN,
                LocalDate.of(2031, 4, 11),
                LocalDate.of(2031, 4, 11),
                MemberStatus.ACTIVE,
                null));

    assertThatThrownBy(() -> service.cancel(JOB_ID, POSTER_ID + 1, new JobCancelRequest(REASON)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).cancelPost(any(), any(), any());
    verify(publisher, never()).publishEvent(any(Object.class));
  }

  private void assertInvalidState() {
    assertThatThrownBy(() -> service.cancel(JOB_ID, POSTER_ID, new JobCancelRequest(REASON)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }
}
