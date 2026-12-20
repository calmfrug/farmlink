package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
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
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

class JobCompleteFinishedServiceTest {

  private static final long ACCEPTED_JOB_ID = 5L;
  private static final long FINISHED_JOB_ID = 6L;
  private static final long SKIPPED_JOB_ID = 7L;
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  private final JobMapper mapper = mock(JobMapper.class);
  private final JobService service =
      new JobService(
          mapper,
          null,
          null,
          null,
          mock(JobDetailConverter.class),
          new StaticListableBeanFactory().getBeanProvider(ApplicationActivityChecker.class),
          OfferCheckers.none(),
          ReportCheckers.none(),
          null,
          null,
          mock(NotificationService.class),
          CLOCK);

  @Test
  @DisplayName(
      "[BAT-01] 대상 공고를 잠근 뒤 ACCEPTED 지원이 있다고 읽히면 completeFinished는 그 공고를 UPDATE하지 않고 반환 건수에서 뺀다")
  void lockedPostWithAcceptedApplicationIsSkipped() {
    when(mapper.findPostForUpdate(ACCEPTED_JOB_ID)).thenReturn(closed(ACCEPTED_JOB_ID));
    when(mapper.findPostForUpdate(FINISHED_JOB_ID)).thenReturn(closed(FINISHED_JOB_ID));
    when(mapper.existsAcceptedApplication(ACCEPTED_JOB_ID)).thenReturn(true);
    when(mapper.existsAcceptedApplication(FINISHED_JOB_ID)).thenReturn(false);

    int completed = service.completeFinished(TARGET, List.of(ACCEPTED_JOB_ID, FINISHED_JOB_ID));

    assertThat(completed).isEqualTo(1);
    verify(mapper).complete(FINISHED_JOB_ID, NOW);
    verify(mapper, never()).complete(eq(ACCEPTED_JOB_ID), any());
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 공고를 잠근 뒤 읽은 상태가 CLOSED가 아니면 completeFinished는 그 공고를 UPDATE하지 않고 반환 건수에서 뺀다")
  void lockedPostNoLongerClosedIsSkipped() {
    when(mapper.findPostForUpdate(SKIPPED_JOB_ID))
        .thenReturn(post(SKIPPED_JOB_ID, JobStatus.COMPLETED, TARGET));
    when(mapper.findPostForUpdate(FINISHED_JOB_ID)).thenReturn(closed(FINISHED_JOB_ID));

    int completed = service.completeFinished(TARGET, List.of(SKIPPED_JOB_ID, FINISHED_JOB_ID));

    assertThat(completed).isEqualTo(1);
    verify(mapper).complete(FINISHED_JOB_ID, NOW);
    verify(mapper, never()).complete(eq(SKIPPED_JOB_ID), any());
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 공고를 잠근 뒤 읽은 마지막 작업일이 targetDate 다음 날인 CLOSED 공고는 completeFinished가 UPDATE하지 않고 반환 건수에서 뺀다")
  void lockedPostEndingAfterTargetDateIsSkipped() {
    when(mapper.findPostForUpdate(SKIPPED_JOB_ID))
        .thenReturn(post(SKIPPED_JOB_ID, JobStatus.CLOSED, TARGET.plusDays(1)));
    when(mapper.findPostForUpdate(FINISHED_JOB_ID)).thenReturn(closed(FINISHED_JOB_ID));

    int completed = service.completeFinished(TARGET, List.of(SKIPPED_JOB_ID, FINISHED_JOB_ID));

    assertThat(completed).isEqualTo(1);
    verify(mapper).complete(FINISHED_JOB_ID, NOW);
    verify(mapper, never()).complete(eq(SKIPPED_JOB_ID), any());
  }

  @Test
  @DisplayName("[BAT-01] completeFinished는 id 역순 목록을 받아도 id 오름차순으로 잠근다")
  void completeFinishedLocksJobsInAscendingIdOrder() {
    when(mapper.findPostForUpdate(ACCEPTED_JOB_ID)).thenReturn(closed(ACCEPTED_JOB_ID));
    when(mapper.findPostForUpdate(FINISHED_JOB_ID)).thenReturn(closed(FINISHED_JOB_ID));
    InOrder order = inOrder(mapper);

    int completed = service.completeFinished(TARGET, List.of(FINISHED_JOB_ID, ACCEPTED_JOB_ID));

    assertThat(completed).isEqualTo(2);
    order.verify(mapper).findPostForUpdate(ACCEPTED_JOB_ID);
    order.verify(mapper).findPostForUpdate(FINISHED_JOB_ID);
    verify(mapper).complete(ACCEPTED_JOB_ID, NOW);
    verify(mapper).complete(FINISHED_JOB_ID, NOW);
  }

  private static JobPost closed(long id) {
    return post(id, JobStatus.CLOSED, TARGET);
  }

  private static JobPost post(long id, JobStatus status, LocalDate lastWorkDate) {
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", id);
    ReflectionTestUtils.setField(post, "status", status);
    ReflectionTestUtils.setField(post, "firstWorkDate", TARGET);
    ReflectionTestUtils.setField(post, "lastWorkDate", lastWorkDate);
    return post;
  }
}
