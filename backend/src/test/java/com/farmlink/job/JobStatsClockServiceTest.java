package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.dto.CursorRequest;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.DateSlot;
import com.farmlink.job.dto.JobDateCountRequest;
import com.farmlink.job.dto.JobSearchRequest;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.OfferCheckers;
import com.farmlink.support.ReportCheckers;
import com.farmlink.support.WeatherProviders;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

class JobStatsClockServiceTest {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final PageRequest PAGE = new PageRequest(0, 20);
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;

  private final JobMapper mapper = mock(JobMapper.class);

  @Test
  @DisplayName("[GRD-07] 공고 검색은 고정 시계의 오늘을 평점 집계 기준일로 매퍼에 넘긴다")
  void searchPassesTodayFromClock() {
    service()
        .search(
            new JobSearchRequest(
                null, null, null, null, null, null, null, null, null, null, null, null, null),
            null,
            new CursorRequest(null, 20));

    verify(mapper)
        .search(
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            eq(LocalDate.of(2031, 4, 1)),
            anyInt(),
            anyLong());
  }

  @Test
  @DisplayName("[JOB-03] 날짜별 공고 수는 고정 시계의 오늘을 매퍼에 넘긴다")
  void countByDatePassesTodayFromClock() {
    LocalDate day = LocalDate.of(2031, 4, 5);

    service()
        .countByDate(
            new JobDateCountRequest(
                day, day, null, null, null, null, null, null, null, null, null, null),
            null);

    verify(mapper)
        .countByDate(
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            eq(LocalDate.of(2031, 4, 1)),
            anyInt());
  }

  @Test
  @DisplayName("[GRD-07] 내 공고 목록은 고정 시계의 오늘을 평점 집계 기준일로 매퍼에 넘긴다")
  void listMinePassesTodayFromClock() {
    service().listMine(POSTER_ID, null, PAGE);

    verify(mapper)
        .findMine(eq(POSTER_ID), any(), eq(LocalDate.of(2031, 4, 1)), anyInt(), anyLong());
  }

  @Test
  @DisplayName("[GRD-07] 관리자 공고 목록은 고정 시계의 오늘을 평점 집계 기준일로 매퍼에 넘긴다")
  void listForAdminPassesTodayFromClock() {
    service().listForAdmin(null, null, false, PAGE);

    verify(mapper)
        .findForAdmin(any(), any(), eq(false), eq(LocalDate.of(2031, 4, 1)), anyInt(), anyLong());
  }

  @Test
  @DisplayName("[GRD-07] 공고 상세는 고정 시계의 오늘을 평점·완료 건수 집계 기준일로 매퍼에 넘긴다")
  void getPassesTodayFromClock() {
    LocalDate workDate = LocalDate.of(2031, 4, 5);
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(
            new JobViewRow(
                JOB_ID, POSTER_ID, JobStatus.OPEN, workDate, workDate, MemberStatus.ACTIVE, null));
    when(mapper.findDetailRow(eq(JOB_ID), any())).thenReturn(detailRow(workDate));
    when(mapper.findWorkDates(JOB_ID)).thenReturn(List.of(workDate));
    when(mapper.findDateSlots(JOB_ID)).thenReturn(List.of(new DateSlot(workDate, 0, 1)));
    when(mapper.findFiles(JOB_ID)).thenReturn(List.of());

    service().get(JOB_ID, null, false);

    verify(mapper).findDetailRow(JOB_ID, LocalDate.of(2031, 4, 1));
  }

  @Test
  @DisplayName("[RPT-09] 다시 보이기는 고정 시계의 처리 시각을 blind_cleared_at으로 매퍼에 넘긴다")
  void unblindPassesNowFromClock() {
    LocalDate workDate = LocalDate.of(2031, 4, 5);
    when(mapper.findPostForUpdate(JOB_ID)).thenReturn(blindedPost());
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(
            new JobViewRow(
                JOB_ID, POSTER_ID, JobStatus.OPEN, workDate, workDate, MemberStatus.ACTIVE, null));
    when(mapper.findDetailRow(eq(JOB_ID), any())).thenReturn(detailRow(workDate));
    when(mapper.findWorkDates(JOB_ID)).thenReturn(List.of(workDate));
    when(mapper.findDateSlots(JOB_ID)).thenReturn(List.of(new DateSlot(workDate, 0, 1)));
    when(mapper.findFiles(JOB_ID)).thenReturn(List.of());

    service().unblind(JOB_ID, 1L);

    verify(mapper).unblindPost(JOB_ID, LocalDateTime.of(2031, 4, 1, 12, 0, 0));
  }

  @Test
  @DisplayName("[BAT-01] 검토 기한 복원은 targetDate - 6일 0시 이전에 가려진 공고를 찾고 고정 시계의 처리 시각으로 다시 보이게 한다")
  void restoreExpiredBlindsPassesDeadlineAndNow() {
    LocalDate targetDate = LocalDate.of(2031, 3, 31);
    when(mapper.findExpiredBlindIds(LocalDateTime.of(2031, 3, 25, 0, 0)))
        .thenReturn(List.of(JOB_ID));
    when(mapper.findPostForUpdate(JOB_ID)).thenReturn(blindedPost());

    int restored = service().restoreExpiredBlinds(targetDate);

    assertThat(restored).isEqualTo(1);
    verify(mapper).unblindPost(JOB_ID, LocalDateTime.of(2031, 4, 1, 12, 0, 0));
  }

  @Test
  @DisplayName("[BAT-01] 잠근 뒤 읽은 공고가 HIDDEN이면 복원은 UPDATE하지 않고 반환 건수에서 뺀다")
  void restoreExpiredBlindsSkipsHiddenAfterLock() {
    when(mapper.findExpiredBlindIds(any())).thenReturn(List.of(JOB_ID));
    JobPost post = blindedPost();
    ReflectionTestUtils.setField(post, "status", JobStatus.HIDDEN);
    when(mapper.findPostForUpdate(JOB_ID)).thenReturn(post);

    int restored = service().restoreExpiredBlinds(LocalDate.of(2031, 3, 31));

    assertThat(restored).isZero();
    verify(mapper, never()).unblindPost(anyLong(), any());
  }

  private static JobPost blindedPost() {
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", JOB_ID);
    ReflectionTestUtils.setField(post, "posterId", POSTER_ID);
    ReflectionTestUtils.setField(post, "title", "제목");
    ReflectionTestUtils.setField(post, "status", JobStatus.OPEN);
    ReflectionTestUtils.setField(post, "blindedAt", LocalDateTime.of(2031, 3, 20, 10, 0));
    return post;
  }

  @SuppressWarnings("unchecked")
  private JobService service() {
    ObjectProvider<ApplicationActivityChecker> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable(any(Supplier.class)))
        .thenReturn(mock(ApplicationActivityChecker.class));
    return new JobService(
        mapper,
        null,
        null,
        null,
        new JobDetailConverter(provider, OfferCheckers.none(), WeatherProviders.none()),
        provider,
        OfferCheckers.none(),
        ReportCheckers.none(),
        null,
        null,
        mock(NotificationService.class),
        FIXED);
  }

  private static JobDetailRow detailRow(LocalDate workDate) {
    return new JobDetailRow(
        JOB_ID,
        "제목",
        "47",
        "경북",
        "FRUIT",
        "과수",
        "HARVEST",
        "수확",
        "사과 수확",
        "경북 안동시",
        null,
        null,
        LocalTime.of(8, 0),
        null,
        0,
        3,
        0,
        120000,
        null,
        null,
        workDate,
        workDate,
        JobStatus.OPEN,
        null,
        null,
        LocalDateTime.of(2031, 3, 1, 9, 0),
        POSTER_ID,
        "김농부",
        "SPROUT",
        0L,
        0,
        0,
        null);
  }
}
