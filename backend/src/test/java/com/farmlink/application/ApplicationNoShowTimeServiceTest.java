package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.ScheduleOwner;
import com.farmlink.application.domain.WorkSchedule;
import com.farmlink.application.dto.AttendanceChoice;
import com.farmlink.application.dto.AttendanceRequest;
import com.farmlink.application.dto.AttendanceResult;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationNoShowTimeServiceTest {

  private static final long SCHEDULE_ID = 11L;
  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);

  @Test
  @DisplayName("[APP-04] (E-10) 작업일이 어제이고 시작 시각 23:00이면 오늘 00:10의 NO_SHOW 체크는 시각과 무관하게 200이다")
  void pastWorkDateIgnoresStartTime() {
    LocalDate yesterday = TODAY.minusDays(1);
    given(yesterday, LocalTime.of(23, 0));

    AttendanceResult result = check("2031-03-31T15:10:00Z", AttendanceChoice.NO_SHOW);

    assertThat(result.schedule().attendance()).isEqualTo(Attendance.NO_SHOW);
  }

  @Test
  @DisplayName(
      "[APP-04] (E-10) 작업일이 내일인 근무를 NO_SHOW로 체크하면 409 INVALID_STATE이고 message가 작업일 판정(6)의 문구다")
  void workDateCheckComesBeforeStartTimeCheck() {
    given(TODAY.plusDays(1), LocalTime.of(8, 0));

    assertThatThrownBy(() -> check("2031-04-01T03:00:00Z", AttendanceChoice.NO_SHOW))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE);
              assertThat(e.getMessage()).isEqualTo("작업일 당일부터 출근을 처리할 수 있습니다.");
            });
  }

  private void given(LocalDate workDate, LocalTime startTime) {
    when(mapper.findScheduleOwner(SCHEDULE_ID))
        .thenReturn(new ScheduleOwner(APPLICATION_ID, JOB_ID, WORKER_ID));
    JobPost post = mock(JobPost.class);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(post.getStartTime()).thenReturn(startTime);
    when(post.getLastWorkDate()).thenReturn(workDate);
    when(jobService.lockOwnedForUpdate(JOB_ID, POSTER_ID)).thenReturn(post);
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "status", ApplicationStatus.ACCEPTED);
    when(mapper.findByIdForUpdate(APPLICATION_ID)).thenReturn(application);
    WorkSchedule schedule =
        new WorkSchedule(
            SCHEDULE_ID,
            APPLICATION_ID,
            WORKER_ID,
            workDate,
            Attendance.PENDING,
            null,
            null,
            startTime,
            null,
            null,
            "123456",
            0);
    when(mapper.findScheduleByIdForUpdate(SCHEDULE_ID)).thenReturn(schedule);
    when(mapper.findSchedulesByApplication(APPLICATION_ID)).thenReturn(List.of(schedule));
    when(mapper.markAttendance(any(), any(), any(), any(), any())).thenReturn(1);
    when(mapper.finish(any(), any(), any())).thenReturn(1);
  }

  private AttendanceResult check(String instant, AttendanceChoice choice) {
    Clock clock = Clock.fixed(Instant.parse(instant), ZoneId.of("Asia/Seoul"));
    ApplicationService service =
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
            clock);
    return service.checkAttendance(SCHEDULE_ID, POSTER_ID, new AttendanceRequest(choice));
  }
}
