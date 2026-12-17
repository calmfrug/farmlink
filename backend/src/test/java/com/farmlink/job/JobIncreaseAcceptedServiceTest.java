package com.farmlink.job;

import static org.mockito.ArgumentMatchers.any;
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

class JobIncreaseAcceptedServiceTest {

  private static final long JOB_ID = 5L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final List<LocalDate> DATES =
      List.of(LocalDate.of(2031, 4, 2), LocalDate.of(2031, 4, 3));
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
  @DisplayName("[APP-02] (E-27) 자리가 남은 날짜가 있으면 고른 날짜의 수락 인원만 1 늘고 공고는 OPEN을 유지한다")
  void vacantDateKeepsOpen() {
    when(mapper.existsVacantDate(JOB_ID, 3)).thenReturn(true);

    service.increaseAccepted(post(), DATES);

    verify(mapper).addAccepted(JOB_ID, DATES, 1);
    verify(mapper, never()).updateStatus(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-02] (E-27) 모든 날짜가 차면 CLOSED가 되고 고정 Clock 시각을 쓴다")
  void allDatesFullCloses() {
    when(mapper.existsVacantDate(JOB_ID, 3)).thenReturn(false);

    service.increaseAccepted(post(), DATES);

    verify(mapper).addAccepted(JOB_ID, DATES, 1);
    verify(mapper).updateStatus(JOB_ID, JobStatus.CLOSED, NOW);
  }

  private static JobPost post() {
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", JOB_ID);
    ReflectionTestUtils.setField(post, "status", JobStatus.OPEN);
    ReflectionTestUtils.setField(post, "headcount", 3);
    return post;
  }
}
