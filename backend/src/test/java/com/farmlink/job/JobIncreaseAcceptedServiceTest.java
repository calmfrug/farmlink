package com.farmlink.job;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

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
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

class JobIncreaseAcceptedServiceTest {

  private static final long JOB_ID = 5L;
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
          ReportCheckers.none(),
          null,
          null,
          mock(NotificationService.class),
          CLOCK);

  @Test
  @DisplayName("[APP-02] 정원 미달이면 accepted_count가 1 늘고 OPEN을 유지하며 고정 Clock 시각을 쓴다")
  void belowHeadcountKeepsOpen() {
    service.increaseAccepted(post(3, 1));

    verify(mapper).updateAccepted(JOB_ID, 2, JobStatus.OPEN, NOW);
  }

  @Test
  @DisplayName("[APP-02] 정원에 닿으면 CLOSED가 되고 고정 Clock 시각을 쓴다")
  void reachingHeadcountCloses() {
    service.increaseAccepted(post(3, 2));

    verify(mapper).updateAccepted(JOB_ID, 3, JobStatus.CLOSED, NOW);
  }

  private static JobPost post(int headcount, int acceptedCount) {
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", JOB_ID);
    ReflectionTestUtils.setField(post, "status", JobStatus.OPEN);
    ReflectionTestUtils.setField(post, "headcount", headcount);
    ReflectionTestUtils.setField(post, "acceptedCount", acceptedCount);
    return post;
  }
}
