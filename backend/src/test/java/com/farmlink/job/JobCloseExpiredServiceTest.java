package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

class JobCloseExpiredServiceTest {

  private static final long CLOSED_JOB_ID = 5L;
  private static final long OPEN_JOB_ID = 6L;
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
  @DisplayName("[BAT-01] 대상 공고를 잠근 뒤 읽은 상태가 OPEN이 아니면 closeExpired는 그 공고를 UPDATE하지 않고 반환 건수에서 뺀다")
  void lockedPostNoLongerOpenIsSkipped() {
    List<Long> jobIds = List.of(CLOSED_JOB_ID, OPEN_JOB_ID);
    when(mapper.findExpiredOpenIdsIn(TARGET, jobIds)).thenReturn(jobIds);
    when(mapper.findPostsForUpdate(List.of(CLOSED_JOB_ID, OPEN_JOB_ID)))
        .thenReturn(
            List.of(post(CLOSED_JOB_ID, JobStatus.CLOSED), post(OPEN_JOB_ID, JobStatus.OPEN)));

    int closed = service.closeExpired(TARGET, jobIds);

    assertThat(closed).isEqualTo(1);
    verify(mapper).findPostsForUpdate(List.of(CLOSED_JOB_ID, OPEN_JOB_ID));
    verify(mapper, never()).findPostForUpdate(any());
    verify(mapper).close(OPEN_JOB_ID, NOW);
    verify(mapper, never()).close(eq(CLOSED_JOB_ID), any());
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 공고를 잠근 뒤 읽은 첫 작업일이 targetDate 다음 날인 OPEN 공고는 closeExpired가 UPDATE하지 않고 반환 건수에서 뺀다")
  void lockedPostStartingAfterTargetDateIsSkipped() {
    List<Long> jobIds = List.of(CLOSED_JOB_ID, OPEN_JOB_ID);
    when(mapper.findExpiredOpenIdsIn(TARGET, jobIds)).thenReturn(jobIds);
    when(mapper.findPostsForUpdate(List.of(CLOSED_JOB_ID, OPEN_JOB_ID)))
        .thenReturn(
            List.of(
                post(CLOSED_JOB_ID, JobStatus.OPEN, TARGET.plusDays(1)),
                post(OPEN_JOB_ID, JobStatus.OPEN)));

    int closed = service.closeExpired(TARGET, jobIds);

    assertThat(closed).isEqualTo(1);
    verify(mapper).findPostsForUpdate(List.of(CLOSED_JOB_ID, OPEN_JOB_ID));
    verify(mapper, never()).findPostForUpdate(any());
    verify(mapper).close(OPEN_JOB_ID, NOW);
    verify(mapper, never()).close(eq(CLOSED_JOB_ID), any());
  }

  @Test
  @DisplayName("[BAT-01] closeExpired는 조회한 대상 공고를 목록 하나로 한 번에 잠그고 한 행씩 잠그지 않는다")
  void locksTargetPostsAtOnce() {
    List<Long> jobIds = List.of(CLOSED_JOB_ID, OPEN_JOB_ID);
    when(mapper.findExpiredOpenIdsIn(TARGET, jobIds)).thenReturn(jobIds);
    when(mapper.findPostsForUpdate(List.of(CLOSED_JOB_ID, OPEN_JOB_ID)))
        .thenReturn(
            List.of(post(CLOSED_JOB_ID, JobStatus.CLOSED), post(OPEN_JOB_ID, JobStatus.OPEN)));

    int closed = service.closeExpired(TARGET, jobIds);

    assertThat(closed).isEqualTo(1);
    verify(mapper).findPostsForUpdate(List.of(CLOSED_JOB_ID, OPEN_JOB_ID));
    verify(mapper, never()).findPostForUpdate(any());
  }

  @Test
  @DisplayName("[BAT-01] closeExpired는 마감 대상 공고 id가 0건이면 잠금 조회를 부르지 않고 0을 돌려준다")
  void noTargetPostsSkipsLockQuery() {
    List<Long> jobIds = List.of(OPEN_JOB_ID);
    when(mapper.findExpiredOpenIdsIn(TARGET, jobIds)).thenReturn(List.of());

    int closed = service.closeExpired(TARGET, jobIds);

    assertThat(closed).isZero();
    verify(mapper, never()).findPostsForUpdate(any());
    verify(mapper, never()).findPostForUpdate(any());
  }

  private static JobPost post(long id, JobStatus status) {
    return post(id, status, TARGET);
  }

  private static JobPost post(long id, JobStatus status, LocalDate firstWorkDate) {
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", id);
    ReflectionTestUtils.setField(post, "status", status);
    ReflectionTestUtils.setField(post, "firstWorkDate", firstWorkDate);
    return post;
  }
}
