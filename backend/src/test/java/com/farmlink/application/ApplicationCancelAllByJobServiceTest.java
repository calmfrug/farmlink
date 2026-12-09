package com.farmlink.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

class ApplicationCancelAllByJobServiceTest {

  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final String REASON = "비가 와서 취소합니다.";
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final ApplicationService service =
      new ApplicationService(
          mapper,
          jobService,
          memberService,
          new StaticListableBeanFactory(Map.of())
              .getBeanProvider(com.farmlink.common.block.MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          CLOCK);

  @Test
  @DisplayName("[JOB-05] 정원이 찬 공고를 취소해도 재오픈하지 않는다: 공고가 CANCELED로 읽혀 accepted_count만 줄인다")
  void doesNotReopen() {
    JobPost canceled = job(JobStatus.CANCELED, 2);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(canceled);
    when(mapper.findActiveByJob(JOB_ID))
        .thenReturn(List.of(application(11, 21, ApplicationStatus.ACCEPTED)));

    service.cancelAllByJob(JOB_ID, TODAY, REASON);

    verify(jobService).decreaseAccepted(canceled, TODAY);
    verify(mapper).cancel(11L, CanceledBy.POSTER, NOW, REASON);
  }

  @Test
  @DisplayName("[JOB-05] 구인자와 ACCEPTED 작업자만 id 오름차순 한 번에 FOR SHARE로 잠근 뒤 취소한다")
  void locksPosterAndAcceptedWorkersOnce() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN, 2));
    when(mapper.findActiveByJob(JOB_ID))
        .thenReturn(
            List.of(
                application(11, 30, ApplicationStatus.APPLIED),
                application(12, 21, ApplicationStatus.ACCEPTED),
                application(13, 5, ApplicationStatus.ACCEPTED)));

    service.cancelAllByJob(JOB_ID, TODAY, REASON);

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(java.util.Set.of(POSTER_ID, 21L, 5L));
    order.verify(mapper).cancel(11L, CanceledBy.POSTER, NOW, REASON);
  }

  @Test
  @DisplayName("[JOB-05] APPLIED 지원은 근무와 accepted_count를 건드리지 않고 CANCELED(POSTER)로 바꾼다")
  void appliedOnlyChangesApplication() {
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job(JobStatus.OPEN, 0));
    when(mapper.findActiveByJob(JOB_ID))
        .thenReturn(List.of(application(11, 30, ApplicationStatus.APPLIED)));

    service.cancelAllByJob(JOB_ID, TODAY, REASON);

    verify(mapper).cancel(11L, CanceledBy.POSTER, NOW, REASON);
    verify(mapper, never()).attendPendingBefore(any(), any(), any());
    verify(mapper, never()).deletePendingFrom(any(), any());
    verify(jobService, never()).decreaseAccepted(any(), any());
  }

  private static JobPost job(JobStatus status, int acceptedCount) {
    JobPost post = new JobPost();
    ReflectionTestUtils.setField(post, "id", JOB_ID);
    ReflectionTestUtils.setField(post, "posterId", POSTER_ID);
    ReflectionTestUtils.setField(post, "status", status);
    ReflectionTestUtils.setField(post, "acceptedCount", acceptedCount);
    return post;
  }

  private static JobApplication application(long id, long applicantId, ApplicationStatus status) {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", id);
    ReflectionTestUtils.setField(application, "jobPostId", JOB_ID);
    ReflectionTestUtils.setField(application, "applicantId", applicantId);
    ReflectionTestUtils.setField(application, "status", status);
    return application;
  }
}
