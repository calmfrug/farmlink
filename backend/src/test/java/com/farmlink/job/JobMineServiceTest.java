package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobSummaryRow;
import com.farmlink.job.domain.OpenDateRow;
import com.farmlink.job.dto.JobSummary;
import com.farmlink.job.dto.MyOpenDates;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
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
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class JobMineServiceTest {

  private static final long POSTER_ID = 7L;
  private static final PageRequest PAGE = new PageRequest(0, 20);

  private final JobMapper mapper = mock(JobMapper.class);
  private final ApplicationActivityChecker checker = mock(ApplicationActivityChecker.class);

  @Test
  @DisplayName("[JOB-01] 본인 공고 OPEN·CLOSED·HIDDEN을 내 공고로 조회하면 editable은 OPEN만 true다")
  void editableOnlyForOpen() {
    stubRows(row(1, JobStatus.OPEN), row(2, JobStatus.CLOSED), row(3, JobStatus.HIDDEN));

    List<JobSummary> content = service().listMine(POSTER_ID, null, PAGE).content();

    assertThat(content).extracting(JobSummary::id).containsExactly(1L, 2L, 3L);
    assertThat(content).extracting(JobSummary::editable).containsExactly(true, false, false);
  }

  @Test
  @DisplayName("[JOB-01] 지원 이력이 없으면 OPEN의 deletable이 true고 CLOSED·HIDDEN은 false다")
  void deletableWithoutApplications() {
    stubRows(row(1, JobStatus.OPEN), row(2, JobStatus.CLOSED), row(3, JobStatus.HIDDEN));

    List<JobSummary> content = service().listMine(POSTER_ID, null, PAGE).content();

    assertThat(content).extracting(JobSummary::deletable).containsExactly(true, false, false);
  }

  @Test
  @DisplayName("[JOB-03] 내 공고 목록에서 HIDDEN 항목은 hiddenReason이 있고 OPEN 항목은 null이다")
  void hiddenReasonOfMine() {
    stubRows(row(1, JobStatus.OPEN), row(2, JobStatus.HIDDEN));

    List<JobSummary> content = service().listMine(POSTER_ID, null, PAGE).content();

    assertThat(content).extracting(JobSummary::hiddenReason).containsExactly(null, "내린 사유");
  }

  @Test
  @DisplayName("[JOB-01] (E-13) 지원 이력이 있다고 답하는 ApplicationActivityChecker면 내 공고의 deletable이 false다")
  void notDeletableWithApplications() {
    stubRows(row(1, JobStatus.OPEN));
    when(checker.jobIdsWithAnyApplication(List.of(1L))).thenReturn(Set.of(1L));

    List<JobSummary> content = service().listMine(POSTER_ID, null, PAGE).content();

    assertThat(content).extracting(JobSummary::editable).containsExactly(true);
    assertThat(content).extracting(JobSummary::deletable).containsExactly(false);
  }

  @Test
  @DisplayName("[SEK-02] UTC로 3월 31일 15시 30분이면 서울의 오늘인 4월 1일 뒤에 시작하는 공고에서 고른다")
  void openDatesUseSeoulToday() {
    LocalDate workDate = LocalDate.of(2031, 4, 2);
    when(mapper.findEarliestOpenDates(POSTER_ID, LocalDate.of(2031, 4, 1)))
        .thenReturn(List.of(new OpenDateRow(1L, "제목", workDate)));
    Clock clock = Clock.fixed(Instant.parse("2031-03-31T15:30:00Z"), ZoneId.of("Asia/Seoul"));

    MyOpenDates found = service(clock).findMyOpenDates(POSTER_ID);

    assertThat(found).isEqualTo(new MyOpenDates(1L, "제목", List.of(workDate)));
  }

  private void stubRows(JobSummaryRow... rows) {
    when(mapper.findMine(eq(POSTER_ID), any(), any(), eq(20), eq(0L))).thenReturn(List.of(rows));
    when(mapper.countMine(eq(POSTER_ID), any())).thenReturn((long) rows.length);
  }

  private JobService service() {
    return service(Clock.systemUTC());
  }

  @SuppressWarnings("unchecked")
  private JobService service(Clock clock) {
    ObjectProvider<ApplicationActivityChecker> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable(any(Supplier.class))).thenReturn(checker);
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
        clock);
  }

  private static JobSummaryRow row(long id, JobStatus status) {
    return new JobSummaryRow(
        id,
        "제목",
        "47",
        "경북",
        "FRUIT",
        "과수",
        "HARVEST",
        "수확",
        "사과 수확",
        LocalDate.of(2031, 4, 1),
        LocalDate.of(2031, 4, 1),
        1,
        120000,
        null,
        LocalTime.of(8, 0),
        null,
        0,
        3,
        0,
        status,
        POSTER_ID,
        "김농부",
        "SPROUT",
        0L,
        0,
        null,
        LocalDateTime.of(2031, 3, 1, 9, 0),
        status == JobStatus.HIDDEN ? "내린 사유" : null,
        null,
        null,
        null);
  }
}
