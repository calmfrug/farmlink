package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
import java.util.Set;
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
    when(mapper.findPostsForUpdate(Set.of(ACCEPTED_JOB_ID, FINISHED_JOB_ID)))
        .thenReturn(List.of(closed(ACCEPTED_JOB_ID), closed(FINISHED_JOB_ID)));
    when(mapper.findIdsWithAcceptedIn(List.of(ACCEPTED_JOB_ID, FINISHED_JOB_ID)))
        .thenReturn(List.of(ACCEPTED_JOB_ID));
    when(mapper.completeLocked(List.of(FINISHED_JOB_ID), NOW)).thenReturn(1);

    int completed = service.completeFinished(TARGET, List.of(ACCEPTED_JOB_ID, FINISHED_JOB_ID));

    assertThat(completed).isEqualTo(1);
    verify(mapper).completeLocked(List.of(FINISHED_JOB_ID), NOW);
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 공고를 잠근 뒤 읽은 상태가 CLOSED가 아니면 completeFinished는 그 공고를 UPDATE하지 않고 반환 건수에서 뺀다")
  void lockedPostNoLongerClosedIsSkipped() {
    when(mapper.findPostsForUpdate(Set.of(SKIPPED_JOB_ID, FINISHED_JOB_ID)))
        .thenReturn(
            List.of(post(SKIPPED_JOB_ID, JobStatus.COMPLETED, TARGET), closed(FINISHED_JOB_ID)));
    when(mapper.findIdsWithAcceptedIn(List.of(FINISHED_JOB_ID))).thenReturn(List.of());
    when(mapper.completeLocked(List.of(FINISHED_JOB_ID), NOW)).thenReturn(1);

    int completed = service.completeFinished(TARGET, List.of(SKIPPED_JOB_ID, FINISHED_JOB_ID));

    assertThat(completed).isEqualTo(1);
    verify(mapper).completeLocked(List.of(FINISHED_JOB_ID), NOW);
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 공고를 잠근 뒤 읽은 마지막 작업일이 targetDate 다음 날인 CLOSED 공고는 completeFinished가 UPDATE하지 않고 반환 건수에서 뺀다")
  void lockedPostEndingAfterTargetDateIsSkipped() {
    when(mapper.findPostsForUpdate(Set.of(SKIPPED_JOB_ID, FINISHED_JOB_ID)))
        .thenReturn(
            List.of(
                post(SKIPPED_JOB_ID, JobStatus.CLOSED, TARGET.plusDays(1)),
                closed(FINISHED_JOB_ID)));
    when(mapper.findIdsWithAcceptedIn(List.of(FINISHED_JOB_ID))).thenReturn(List.of());
    when(mapper.completeLocked(List.of(FINISHED_JOB_ID), NOW)).thenReturn(1);

    int completed = service.completeFinished(TARGET, List.of(SKIPPED_JOB_ID, FINISHED_JOB_ID));

    assertThat(completed).isEqualTo(1);
    verify(mapper).completeLocked(List.of(FINISHED_JOB_ID), NOW);
  }

  @Test
  @DisplayName(
      "[BAT-01] completeFinished는 id 역순 목록을 받아도 id 집합을 잠그고, ACCEPTED가 남은 공고·이미 COMPLETED인 공고·날짜가 안 지난 공고를 빼고 통과한 공고만 한 문장으로 완료한다")
  void completeFinishedOnlyCompletesEligibleJobs() {
    long completedAlreadyId = 8L;
    long notYetId = 9L;
    when(mapper.findPostsForUpdate(
            Set.of(ACCEPTED_JOB_ID, FINISHED_JOB_ID, completedAlreadyId, notYetId)))
        .thenReturn(
            List.of(
                closed(ACCEPTED_JOB_ID),
                closed(FINISHED_JOB_ID),
                post(completedAlreadyId, JobStatus.COMPLETED, TARGET),
                post(notYetId, JobStatus.CLOSED, TARGET.plusDays(1))));
    when(mapper.findIdsWithAcceptedIn(List.of(ACCEPTED_JOB_ID, FINISHED_JOB_ID)))
        .thenReturn(List.of(ACCEPTED_JOB_ID));
    when(mapper.completeLocked(List.of(FINISHED_JOB_ID), NOW)).thenReturn(1);

    int completed =
        service.completeFinished(
            TARGET, List.of(notYetId, FINISHED_JOB_ID, completedAlreadyId, ACCEPTED_JOB_ID));

    assertThat(completed).isEqualTo(1);
    InOrder order = inOrder(mapper);
    order
        .verify(mapper)
        .findPostsForUpdate(Set.of(ACCEPTED_JOB_ID, FINISHED_JOB_ID, completedAlreadyId, notYetId));
    order.verify(mapper).findIdsWithAcceptedIn(List.of(ACCEPTED_JOB_ID, FINISHED_JOB_ID));
    order.verify(mapper).completeLocked(List.of(FINISHED_JOB_ID), NOW);
  }

  @Test
  @DisplayName("[BAT-01] completeFinished는 빈 목록이면 공고를 잠그지 않고 0을 돌려준다")
  void emptyListSkipsLock() {
    int completed = service.completeFinished(TARGET, List.of());

    assertThat(completed).isZero();
    verify(mapper, never()).findPostsForUpdate(any());
    verify(mapper, never()).completeLocked(any(), any());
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
