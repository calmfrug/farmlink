package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Transactional
class ApplicationCancelAppliedOfStartedJobsServiceTest extends IntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-03-25T01:02:03Z"), ZoneId.of("Asia/Seoul"));

  @Autowired ApplicationMapper mapper;
  @Autowired JobService jobService;
  @Autowired MemberService memberService;
  @Autowired SettlementService settlementService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName(
      "[BAT-01] (E-14) cancelAppliedOfStartedJobs는 여러 공고의 APPLIED 지원을 공고와 무관하게 id 오름차순 목록으로 한 번에 잠그고 한 행씩 잠그지 않는다")
  void locksApplicationsAcrossJobsInIdOrder() {
    long poster = MemberFixture.insert(jdbc, encoder, "cas-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "cas-worker@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, poster, "OPEN");
    long highJob = JobFixture.insert(jdbc, poster, "OPEN");
    long firstOnHighJob = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED");
    long secondOnLowJob = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED");
    assertThat(firstOnHighJob).isLessThan(secondOnLowJob);
    ApplicationMapper spied = Mockito.spy(mapper);

    int canceled = serviceOver(spied).cancelAppliedOfStartedJobs(List.of(lowJob, highJob));

    assertThat(canceled).isEqualTo(2);
    verify(spied).findByIdsForUpdate(List.of(firstOnHighJob, secondOnLowJob));
    verify(spied, never()).findByIdForUpdate(any());
    assertThat(status(firstOnHighJob)).isEqualTo("CANCELED");
    assertThat(status(secondOnLowJob)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName("[BAT-01] (E-14) cancelAppliedOfStartedJobs는 잠근 뒤 APPLIED가 아닌 행은 바꾸지 않고 건수에서 뺀다")
  void skipsRowsNoLongerApplied() {
    long poster = MemberFixture.insert(jdbc, encoder, "cas-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "cas-worker@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, poster, "OPEN");
    long highJob = JobFixture.insert(jdbc, poster, "OPEN");
    long applied = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED");
    long alreadyCanceled = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED");
    ApplicationMapper spied = Mockito.spy(mapper);
    doReturn(
            List.of(
                row(applied, lowJob, worker, ApplicationStatus.APPLIED),
                row(alreadyCanceled, highJob, worker, ApplicationStatus.CANCELED)))
        .when(spied)
        .findByIdsForUpdate(List.of(applied, alreadyCanceled));

    int canceled = serviceOver(spied).cancelAppliedOfStartedJobs(List.of(lowJob, highJob));

    assertThat(canceled).isEqualTo(1);
    verify(spied).findByIdsForUpdate(List.of(applied, alreadyCanceled));
    assertThat(status(applied)).isEqualTo("CANCELED");
    assertThat(status(alreadyCanceled)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[BAT-01] (E-14) 모집 마감 대상 지원이 0건이면 잠금 조회를 부르지 않고 0을 돌려준다")
  void noTargetsDoesNotLock() {
    long poster = MemberFixture.insert(jdbc, encoder, "cas-poster@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    ApplicationMapper spied = Mockito.spy(mapper);

    int canceled = serviceOver(spied).cancelAppliedOfStartedJobs(List.of(job));

    assertThat(canceled).isZero();
    verify(spied, never()).findByIdsForUpdate(any());
  }

  private static JobApplication row(
      long id, long jobPostId, long applicantId, ApplicationStatus status) {
    JobApplication application = new JobApplication();
    ReflectionTestUtils.setField(application, "id", id);
    ReflectionTestUtils.setField(application, "jobPostId", jobPostId);
    ReflectionTestUtils.setField(application, "applicantId", applicantId);
    ReflectionTestUtils.setField(application, "status", status);
    return application;
  }

  private String status(long id) {
    return jdbc.queryForObject("SELECT status FROM job_application WHERE id = ?", String.class, id);
  }

  private ApplicationService serviceOver(ApplicationMapper applicationMapper) {
    return new ApplicationService(
        applicationMapper,
        jobService,
        memberService,
        settlementService,
        mock(NotificationService.class),
        mock(ApplicationBackfillService.class),
        new StaticListableBeanFactory(Map.of()).getBeanProvider(MemberBlockPolicy.class),
        new ApplicationItemConverter(),
        TransactionOperations.withoutTransaction(),
        FIXED);
  }
}
