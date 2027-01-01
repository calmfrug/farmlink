package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationDateRow;
import com.farmlink.application.domain.WaitingApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.BackfillShortException;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.service.JobService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

class ApplicationBackfillServiceTest {

  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final LocalDate D1 = LocalDate.of(2031, 4, 3);
  private static final LocalDate D2 = LocalDate.of(2031, 4, 4);

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final NotificationService notificationService = mock(NotificationService.class);
  private final ApplicationBackfillService service =
      new ApplicationBackfillService(mapper, jobService, notificationService);
  private final JobPost job = mock(JobPost.class);

  @Test
  @DisplayName("[APP-05] 비었던 날짜가 모두 다시 차면 남은 후보는 근무를 넣어 보지 않고 멈춘다")
  void stopsWhenFreedDatesAreFull() {
    givenJob();
    givenDates(row(1L, D1), row(2L, D2));
    when(jobService.findFullDates(job, Set.of(D1, D2))).thenReturn(List.of(), List.of(D1));
    when(mapper.accept(any(), any())).thenReturn(1);

    int accepted = service.acceptWaiting(job, List.of(D1), waiting(1L, 2L), false, TODAY, NOW);

    assertThat(accepted).isEqualTo(1);
    verify(mapper).accept(1L, NOW);
    verify(mapper, times(1)).insertSchedules(any(), any(), any());
    verify(jobService, times(2)).findFullDates(job, Set.of(D1, D2));
  }

  @Test
  @DisplayName("[APP-05] 앞 후보를 수락해 찬 날짜를 고른 다음 후보는 건너뛰고 남은 날짜를 고른 후보를 수락한다")
  void rereadsFullDatesAfterEachAccept() {
    givenJob();
    givenDates(row(1L, D1), row(2L, D1), row(2L, D2), row(3L, D2));
    when(jobService.findFullDates(job, Set.of(D1, D2)))
        .thenReturn(List.of(), List.of(D1), List.of(D1, D2));
    when(mapper.accept(any(), any())).thenReturn(1);

    int accepted =
        service.acceptWaiting(job, List.of(D1, D2), waiting(1L, 2L, 3L), false, TODAY, NOW);

    assertThat(accepted).isEqualTo(2);
    verify(mapper).accept(1L, NOW);
    verify(mapper, never()).accept(eq(2L), any());
    verify(mapper).accept(3L, NOW);
    verify(notificationService)
        .notify(13L, NotificationType.BACKFILL_ACCEPTED_TO_WORKER, JOB_ID, 3L, "공고");
    verify(notificationService)
        .notify(
            POSTER_ID,
            NotificationType.BACKFILL_ACCEPTED_TO_POSTER,
            JOB_ID,
            null,
            "공고",
            Map.of("count", "2"));
  }

  @Test
  @DisplayName("[APP-05] 같은 날 다른 근무가 있는 후보는 근무를 넣어 보지 않고 다음 후보를 수락한다")
  void skipsConflictedWithoutInsert() {
    givenJob();
    givenDates(row(1L, D1), row(2L, D1));
    when(mapper.findIdsWithScheduleConflict(List.of(1L, 2L))).thenReturn(List.of(1L));
    when(jobService.findFullDates(job, Set.of(D1))).thenReturn(List.of(), List.of(D1));
    when(mapper.accept(any(), any())).thenReturn(1);

    int accepted = service.acceptWaiting(job, List.of(D1), waiting(1L, 2L), false, TODAY, NOW);

    assertThat(accepted).isEqualTo(1);
    verify(mapper, never()).insertSchedules(eq(1L), any(), any());
    verify(mapper).accept(2L, NOW);
  }

  @Test
  @DisplayName("[APP-05] 미리 찾지 못한 날짜 중복으로 근무 INSERT가 실패하면 그 후보만 건너뛰고 다음 후보를 수락한다")
  void skipsCandidateWhenInsertFails() {
    givenJob();
    givenDates(row(1L, D1), row(2L, D1));
    when(jobService.findFullDates(job, Set.of(D1))).thenReturn(List.of(), List.of(D1));
    doThrow(new DuplicateKeyException("uk_work_schedule_worker_date"))
        .when(mapper)
        .insertSchedules(eq(1L), any(), any());
    when(mapper.accept(any(), any())).thenReturn(1);

    int accepted = service.acceptWaiting(job, List.of(D1), waiting(1L, 2L), false, TODAY, NOW);

    assertThat(accepted).isEqualTo(1);
    verify(mapper, never()).accept(eq(1L), any());
    verify(mapper).accept(2L, NOW);
  }

  @Test
  @DisplayName("[APP-05] 후보의 수락이 바꾼 행이 없으면 예외를 던지고 수락 인원을 올리지 않는다")
  void unchangedRowFails() {
    givenJob();
    givenDates(row(1L, D1));
    when(jobService.findFullDates(job, Set.of(D1))).thenReturn(List.of());
    when(mapper.accept(1L, NOW)).thenReturn(0);

    assertThatThrownBy(
            () -> service.acceptWaiting(job, List.of(D1), waiting(1L), false, TODAY, NOW))
        .isInstanceOf(IllegalStateException.class);
    verify(jobService, never()).increaseAccepted(any(), any());
  }

  @Test
  @DisplayName(
      "[APP-05] 잠근 후보로 비었던 날짜를 채우지 못했는데 잠그지 않은 대기자가 남았으면 BackfillShortException을 던지고 구인자 알림을 만들지 않는다")
  void shortWhenFreedDateRemainsAndMoreWaiting() {
    givenJob();
    givenDates(row(1L, D1), row(2L, D1));
    when(jobService.findFullDates(job, Set.of(D1))).thenReturn(List.of());
    when(mapper.findIdsWithScheduleConflict(List.of(1L, 2L))).thenReturn(List.of(1L, 2L));

    assertThatThrownBy(
            () -> service.acceptWaiting(job, List.of(D1), waiting(1L, 2L), true, TODAY, NOW))
        .isInstanceOf(BackfillShortException.class);
    verify(notificationService, never()).notify(any(), any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-05] 잠근 후보가 하나도 남지 않았는데 잠그지 않은 대기자가 남았으면 BackfillShortException을 던진다")
  void shortWhenNoLockedWaitingAndMoreWaiting() {
    givenJob();

    assertThatThrownBy(() -> service.acceptWaiting(job, List.of(D1), List.of(), true, TODAY, NOW))
        .isInstanceOf(BackfillShortException.class);
  }

  @Test
  @DisplayName("[APP-05] 잠근 후보로 비었던 날짜가 모두 차면 잠그지 않은 대기자가 남아도 그대로 끝난다")
  void notShortWhenFreedDatesAreFull() {
    givenJob();
    givenDates(row(1L, D1));
    when(jobService.findFullDates(job, Set.of(D1))).thenReturn(List.of(), List.of(D1));
    when(mapper.accept(any(), any())).thenReturn(1);

    int accepted = service.acceptWaiting(job, List.of(D1), waiting(1L), true, TODAY, NOW);

    assertThat(accepted).isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-05] 미리 계산: 첫 대기자가 비었던 날짜를 채우면 첫 대기자만 잠글 범위다")
  void aheadIsFirstWaitingWhenItFills() {
    givenDates(row(1L, D1), row(2L, D1), row(3L, D1));
    when(jobService.findFullDates(job, Set.of(D1))).thenReturn(List.of(D1));

    List<WaitingApplication> ahead = service.findAhead(job, List.of(D1), waiting(1L, 2L, 3L));

    assertThat(ahead).isEqualTo(waiting(1L));
  }

  @Test
  @DisplayName(
      "[APP-05] 미리 계산: 같은 날 다른 근무가 있는 대기자, 지원자가 ACTIVE가 아닌 대기자, 여전히 가득 찬 날짜를 고른 대기자는 범위에 넣고 그다음에 채우는 대기자까지가 범위다")
  void aheadIncludesSkippedWaiting() {
    givenDates(row(1L, D1), row(2L, D1), row(3L, D1), row(3L, D2), row(4L, D1), row(5L, D1));
    List<Long> ids = List.of(1L, 2L, 3L, 4L, 5L);
    when(mapper.findIdsWithScheduleConflict(ids)).thenReturn(List.of(1L));
    when(mapper.findIdsOfInactiveApplicant(ids)).thenReturn(List.of(2L));
    when(jobService.findFullDates(job, Set.of(D1, D2))).thenReturn(List.of(D1, D2));

    List<WaitingApplication> ahead =
        service.findAhead(job, List.of(D1), waiting(1L, 2L, 3L, 4L, 5L));

    assertThat(ahead).isEqualTo(waiting(1L, 2L, 3L, 4L));
  }

  @Test
  @DisplayName("[APP-05] 미리 계산: 비었던 날짜가 둘이면 둘 다 찰 때까지가 범위이고 앞 대기자가 채운 날짜를 고른 대기자는 채운 것으로 세지 않는다")
  void aheadReachesUntilEveryFreedDateFills() {
    givenDates(row(1L, D1), row(2L, D1), row(2L, D2), row(3L, D2), row(4L, D2));
    when(jobService.findFullDates(job, Set.of(D1, D2))).thenReturn(List.of(D1, D2));

    List<WaitingApplication> ahead =
        service.findAhead(job, List.of(D1, D2), waiting(1L, 2L, 3L, 4L));

    assertThat(ahead).isEqualTo(waiting(1L, 2L, 3L));
  }

  @Test
  @DisplayName("[APP-05] 미리 계산: 비었던 날짜를 채울 대기자가 없으면 대기자 전원이 범위다")
  void aheadIsAllWhenNobodyFills() {
    givenDates(row(1L, D1), row(2L, D1));
    when(mapper.findIdsWithScheduleConflict(List.of(1L, 2L))).thenReturn(List.of(1L, 2L));
    when(jobService.findFullDates(job, Set.of(D1))).thenReturn(List.of(D1));

    List<WaitingApplication> ahead = service.findAhead(job, List.of(D1), waiting(1L, 2L));

    assertThat(ahead).isEqualTo(waiting(1L, 2L));
  }

  @Test
  @DisplayName("[APP-05] 미리 계산: 대기자가 없으면 조회하지 않는다")
  void aheadOfNoWaitingReadsNothing() {
    List<WaitingApplication> ahead = service.findAhead(job, List.of(D1), List.of());

    assertThat(ahead).isEmpty();
    verifyNoInteractions(mapper, jobService);
  }

  private void givenJob() {
    when(job.getId()).thenReturn(JOB_ID);
    when(job.getPosterId()).thenReturn(POSTER_ID);
    when(job.getTitle()).thenReturn("공고");
    when(job.getFirstWorkDate()).thenReturn(D1);
  }

  private void givenDates(ApplicationDateRow... rows) {
    when(mapper.findDatesByApplications(any())).thenReturn(List.of(rows));
  }

  private static ApplicationDateRow row(long applicationId, LocalDate workDate) {
    return new ApplicationDateRow(applicationId, workDate);
  }

  private static List<WaitingApplication> waiting(Long... ids) {
    return Stream.of(ids).map(id -> new WaitingApplication(id, id + 10)).toList();
  }
}
