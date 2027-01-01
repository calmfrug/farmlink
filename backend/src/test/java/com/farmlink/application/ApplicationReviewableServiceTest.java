package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicantSort;
import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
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
import org.springframework.transaction.support.TransactionOperations;

class ApplicationReviewableServiceTest {

  private static final long APPLICATION_ID = 3L;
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

  @Test
  @DisplayName("[REV-01] (E-07) NO_SHOW 지원을 작업자가 조회하면 reviewable false이고 구인자가 조회하면 true다")
  void noShowIsReviewableOnlyForPoster() {
    when(mapper.findRowById(eq(APPLICATION_ID), any()))
        .thenReturn(row(ApplicationStatus.NO_SHOW, LocalDateTime.of(2031, 3, 31, 18, 0), false));

    ApplicationItem forWorker = service.get(APPLICATION_ID, WORKER_ID);
    ApplicationItem forPoster = service.get(APPLICATION_ID, POSTER_ID);

    assertThat(forWorker.reviewable()).isFalse();
    assertThat(forPoster.reviewable()).isTrue();
  }

  @Test
  @DisplayName(
      "[REV-01] 내 지원 목록의 COMPLETED 지원은 고정 시계 기준 기한 안이면 reviewable true, 이미 썼으면 false·myReviewWritten true다")
  void mineListUsesFixedClockWindowAndWrittenFlag() {
    when(mapper.findMineRows(eq(WORKER_ID), isNull(), eq(20), eq(0L)))
        .thenReturn(
            List.of(
                row(ApplicationStatus.COMPLETED, LocalDateTime.of(2031, 3, 18, 9, 0), false),
                row(ApplicationStatus.COMPLETED, LocalDateTime.of(2031, 3, 17, 9, 0), false),
                row(ApplicationStatus.COMPLETED, LocalDateTime.of(2031, 3, 31, 9, 0), true)));
    when(mapper.countMine(WORKER_ID, null)).thenReturn(3L);

    List<ApplicationItem> items =
        service.listMine(WORKER_ID, null, new PageRequest(0, 20)).content();

    assertThat(items)
        .extracting(ApplicationItem::reviewable, ApplicationItem::myReviewWritten)
        .containsExactly(tuple(true, false), tuple(false, false), tuple(false, true));
  }

  @Test
  @DisplayName("[APP-04] 오늘 근무 조회는 고정 시계의 오늘 날짜로 근무를 찾는다")
  void todayWorkUsesFixedClockDate() {
    assertThat(service.getTodayWork(WORKER_ID).application()).isNull();

    verify(mapper).findScheduleOfWorkerOn(WORKER_ID, LocalDate.of(2031, 4, 1));
  }

  @Test
  @DisplayName("[REV-01] 공고별 지원자 목록에서 구인자의 reviewable은 구인자가 쓴 평가로 판정한다")
  void posterListUsesPosterWrittenFlag() {
    when(mapper.findPosterIdOfJob(5L)).thenReturn(POSTER_ID);
    when(mapper.findByJobRows(eq(5L), isNull(), isNull(), any(), any(), eq(20), eq(0L)))
        .thenReturn(
            List.of(
                row(ApplicationStatus.COMPLETED, LocalDateTime.of(2031, 3, 31, 9, 0), false, true),
                row(
                    ApplicationStatus.COMPLETED,
                    LocalDateTime.of(2031, 3, 31, 9, 0),
                    true,
                    false)));
    when(mapper.countByJob(5L, null, null)).thenReturn(2L);

    List<ApplicationItem> items =
        service
            .listByJob(5L, POSTER_ID, null, null, ApplicantSort.appliedAt, new PageRequest(0, 20))
            .content();

    assertThat(items)
        .extracting(ApplicationItem::reviewable, ApplicationItem::myReviewWritten)
        .containsExactly(tuple(false, true), tuple(true, false));
  }

  private static ApplicationRow row(
      ApplicationStatus status, LocalDateTime finishedAt, boolean workerWritten) {
    return row(status, finishedAt, workerWritten, false);
  }

  private static ApplicationRow row(
      ApplicationStatus status,
      LocalDateTime finishedAt,
      boolean workerWritten,
      boolean posterWritten) {
    return new ApplicationRow(
        APPLICATION_ID,
        status,
        null,
        null,
        null,
        null,
        null,
        finishedAt,
        null,
        null,
        5L,
        "공고",
        JobStatus.OPEN,
        LocalDate.of(2031, 3, 1),
        LocalDate.of(2031, 3, 2),
        120000,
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
        workerWritten,
        posterWritten,
        false);
  }
}
