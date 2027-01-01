package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicantSort;
import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationPartyAccessServiceTest {

  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final long STRANGER_ID = 99L;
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
  @DisplayName("[APP-01] 조회할 수 있는 공고에서 당사자가 아닌 회원이 지원을 조회하면 403 FORBIDDEN이다")
  void getByStrangerIsForbidden() {
    givenApplicationOnViewableJob();

    assertForbidden(() -> service.get(APPLICATION_ID, STRANGER_ID));
  }

  @Test
  @DisplayName("[APP-04] 조회할 수 있는 공고에서 당사자가 아닌 회원이 근무 일정을 조회하면 403 FORBIDDEN이고 일정을 읽지 않는다")
  void getSchedulesByStrangerIsForbidden() {
    givenApplicationOnViewableJob();

    assertForbidden(() -> service.getSchedules(APPLICATION_ID, STRANGER_ID));

    verify(mapper, never()).findSchedulesByApplication(any());
  }

  @Test
  @DisplayName("[GRD-07] 조회할 수 있는 공고에서 구인자가 아닌 회원이 지원 목록을 조회하면 403 FORBIDDEN이고 목록을 읽지 않는다")
  void listByJobByStrangerIsForbidden() {
    when(mapper.findPosterIdOfJob(JOB_ID)).thenReturn(POSTER_ID);
    when(jobService.requireViewable(JOB_ID, new Viewer(STRANGER_ID, false)))
        .thenReturn(
            new JobView(
                JOB_ID,
                POSTER_ID,
                JobStatus.OPEN,
                LocalDate.of(2031, 4, 10),
                LocalDate.of(2031, 4, 11)));

    assertForbidden(() ->
        service.listByJob(
            JOB_ID, STRANGER_ID, null, null, ApplicantSort.appliedAt, new PageRequest(0, 20)));

    verify(mapper, never()).findByJobRows(any(), any(), any(), any(), any(), anyInt(), anyLong());
  }

  @Test
  @DisplayName("[GRD-07] 구인자 본인의 지원 목록 조회는 공고 조회 가능 여부(requireViewable)를 보지 않는다")
  void listByJobByPosterSkipsViewableCheck() {
    when(mapper.findPosterIdOfJob(JOB_ID)).thenReturn(POSTER_ID);

    service.listByJob(
        JOB_ID, POSTER_ID, null, null, ApplicantSort.appliedAt, new PageRequest(0, 20));

    verify(jobService, never()).requireViewable(any(), any());
  }

  private void assertForbidden(Runnable call) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
  }

  private void givenApplicationOnViewableJob() {
    when(mapper.findRowById(eq(APPLICATION_ID), any())).thenReturn(row());
  }

  private static ApplicationRow row() {
    return new ApplicationRow(
        APPLICATION_ID,
        ApplicationStatus.APPLIED,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        JOB_ID,
        "공고",
        JobStatus.OPEN,
        null,
        null,
        1,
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
        false,
        false,
        false);
  }
}
