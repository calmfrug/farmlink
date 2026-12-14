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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

class JobDecreaseAcceptedServiceTest {

  private static final long JOB_ID = 5L;
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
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
  @DisplayName("[APP-02] (E-02) 정원이 차서 CLOSED인 공고는 오늘 < 첫 작업일이면 accepted_count가 줄고 OPEN이 된다")
  void closedBeforeFirstWorkDateReopens() {
    service.decreaseAccepted(post(JobStatus.CLOSED, 3, TODAY.plusDays(1)), TODAY);

    verify(mapper).updateAccepted(JOB_ID, 2, JobStatus.OPEN, NOW);
  }

  @Test
  @DisplayName("[APP-02] (E-02) 오늘 == 첫 작업일이면 accepted_count는 줄고 공고는 CLOSED를 유지한다")
  void closedOnFirstWorkDateStaysClosed() {
    service.decreaseAccepted(post(JobStatus.CLOSED, 3, TODAY), TODAY);

    verify(mapper).updateAccepted(JOB_ID, 2, JobStatus.CLOSED, NOW);
  }

  @Test
  @DisplayName("[APP-02] (E-02) 배치가 마감한 CLOSED 공고(첫 작업일 지남)는 accepted_count만 줄고 CLOSED를 유지한다")
  void closedByBatchStaysClosed() {
    service.decreaseAccepted(post(JobStatus.CLOSED, 2, TODAY.minusDays(2)), TODAY);

    verify(mapper).updateAccepted(JOB_ID, 1, JobStatus.CLOSED, NOW);
  }

  @Test
  @DisplayName("[APP-02] OPEN 공고는 accepted_count가 1 줄고 OPEN을 유지한다")
  void openStaysOpen() {
    service.decreaseAccepted(post(JobStatus.OPEN, 2, TODAY.plusDays(3)), TODAY);

    verify(mapper).updateAccepted(JOB_ID, 1, JobStatus.OPEN, NOW);
  }

  private static JobPost post(JobStatus status, int acceptedCount, LocalDate firstWorkDate) {
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", JOB_ID);
    ReflectionTestUtils.setField(post, "status", status);
    ReflectionTestUtils.setField(post, "headcount", 3);
    ReflectionTestUtils.setField(post, "acceptedCount", acceptedCount);
    ReflectionTestUtils.setField(post, "firstWorkDate", firstWorkDate);
    return post;
  }
}
