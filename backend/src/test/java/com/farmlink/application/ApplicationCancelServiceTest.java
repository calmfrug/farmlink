package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

class ApplicationCancelServiceTest {

  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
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
          new StaticListableBeanFactory(Map.of())
              .getBeanProvider(com.farmlink.common.block.MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          CLOCK);

  @Test
  @DisplayName("[APP-01] CANCELED 지원을 다시 취소하면 409 INVALID_STATE이고 갱신하지 않는다")
  void canceledIsInvalidState() {
    givenApplication(ApplicationStatus.CANCELED);

    assertInvalidState();

    verify(mapper, never()).cancel(any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-01] REJECTED 지원을 취소하면 409 INVALID_STATE이고 갱신하지 않는다")
  void rejectedIsInvalidState() {
    givenApplication(ApplicationStatus.REJECTED);

    assertInvalidState();

    verify(mapper, never()).cancel(any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-01] ACCEPTED 지원은 이 단계에서 409 INVALID_STATE다")
  void acceptedIsInvalidState() {
    givenApplication(ApplicationStatus.ACCEPTED);

    assertInvalidState();
  }

  @Test
  @DisplayName("[APP-01] 당사자가 아닌 회원이 취소하면 403 FORBIDDEN이고 갱신하지 않는다")
  void strangerIsForbidden() {
    givenApplication(ApplicationStatus.APPLIED);

    assertThatThrownBy(() -> service.cancel(APPLICATION_ID, 99L, null))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).cancel(any(), any(), any(), any());
  }

  @Test
  @DisplayName("[APP-01] APPLIED 지원을 작업자가 취소하면 고정 시계의 시각과 APPLICANT로 갱신한다")
  void cancelsWithFixedClock() {
    givenApplication(ApplicationStatus.APPLIED);

    service.cancel(APPLICATION_ID, WORKER_ID, "사정이 생겼습니다.");

    verify(mapper)
        .cancel(
            APPLICATION_ID,
            CanceledBy.APPLICANT,
            LocalDateTime.of(2031, 4, 1, 12, 0, 0),
            "사정이 생겼습니다.");
  }

  private void assertInvalidState() {
    assertThatThrownBy(() -> service.cancel(APPLICATION_ID, WORKER_ID, null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }

  private void givenApplication(ApplicationStatus status) {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", APPLICATION_ID);
    ReflectionTestUtils.setField(application, "jobPostId", JOB_ID);
    ReflectionTestUtils.setField(application, "applicantId", WORKER_ID);
    ReflectionTestUtils.setField(application, "status", status);
    JobPost post = mock(JobPost.class);
    when(post.getId()).thenReturn(JOB_ID);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(mapper.findById(APPLICATION_ID)).thenReturn(application);
    when(mapper.findByIdForUpdate(APPLICATION_ID)).thenReturn(application);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(post);
    when(mapper.findRowById(APPLICATION_ID))
        .thenReturn(
            new ApplicationRow(
                APPLICATION_ID,
                ApplicationStatus.CANCELED,
                CanceledBy.APPLICANT,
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
                POSTER_ID,
                "구인자",
                WORKER_ID,
                "작업자",
                "SPROUT"));
  }
}
