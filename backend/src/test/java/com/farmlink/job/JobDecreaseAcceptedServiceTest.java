package com.farmlink.job;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

class JobDecreaseAcceptedServiceTest {

  private static final long JOB_ID = 5L;
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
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
  @DisplayName("[APP-02] (E-02) 모든 날짜가 차서 CLOSED인 공고는 오늘 < 첫 작업일이면 고른 날짜의 수락 인원이 1씩 줄고 OPEN이 된다")
  void closedBeforeFirstWorkDateReopens() {
    service.decreaseAccepted(post(JobStatus.CLOSED, TODAY.plusDays(1)), DATES, TODAY);

    verify(mapper).addAccepted(JOB_ID, DATES, -1);
    verify(mapper).updateStatus(JOB_ID, JobStatus.OPEN, NOW);
  }

  @Test
  @DisplayName("[APP-02] (E-02) 오늘 == 첫 작업일이면 수락 인원은 줄고 공고는 CLOSED를 유지한다")
  void closedOnFirstWorkDateStaysClosed() {
    service.decreaseAccepted(post(JobStatus.CLOSED, TODAY), DATES, TODAY);

    verify(mapper).addAccepted(JOB_ID, DATES, -1);
    verify(mapper, never()).updateStatus(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-02] (E-02) 배치가 마감한 CLOSED 공고(첫 작업일 지남)는 수락 인원만 줄고 CLOSED를 유지한다")
  void closedByBatchStaysClosed() {
    service.decreaseAccepted(post(JobStatus.CLOSED, TODAY.minusDays(2)), DATES, TODAY);

    verify(mapper).addAccepted(JOB_ID, DATES, -1);
    verify(mapper, never()).updateStatus(any(), any(), any());
  }

  @Test
  @DisplayName("[APP-02] OPEN 공고는 수락 인원만 1 줄고 상태를 바꾸지 않는다")
  void openStaysOpen() {
    service.decreaseAccepted(post(JobStatus.OPEN, TODAY.plusDays(3)), DATES, TODAY);

    verify(mapper).addAccepted(JOB_ID, DATES, -1);
    verify(mapper, never()).updateStatus(any(), any(), any());
  }

  @Test
  @DisplayName(
      "[JOB-05] 여러 지원의 수락 인원을 날짜별 건수로 받으면 건수가 같은 날짜를 한 문장으로 줄이고, 첫 작업일 전인 CLOSED 공고는 OPEN이 된다")
  void decreasesByCountPerDate() {
    LocalDate third = LocalDate.of(2031, 4, 4);

    service.decreaseAcceptedByDate(
        post(JobStatus.CLOSED, TODAY.plusDays(1)),
        Map.of(DATES.get(0), 2L, DATES.get(1), 2L, third, 1L),
        TODAY);

    verify(mapper).addAccepted(JOB_ID, DATES, -2);
    verify(mapper).addAccepted(JOB_ID, List.of(third), -1);
    verify(mapper).updateStatus(JOB_ID, JobStatus.OPEN, NOW);
  }

  private static JobPost post(JobStatus status, LocalDate firstWorkDate) {
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", JOB_ID);
    ReflectionTestUtils.setField(post, "status", status);
    ReflectionTestUtils.setField(post, "headcount", 3);
    ReflectionTestUtils.setField(post, "firstWorkDate", firstWorkDate);
    return post;
  }
}
