package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.job.domain.JobPost;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Transactional
class ApplicationExpireServiceTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-03-25T01:02:03Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 25);
  private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2031, 3, 25, 10, 2, 3);
  private static final LocalDateTime LONG_AGO = LocalDateTime.of(2020, 1, 1, 9, 0);

  @Autowired ApplicationMapper mapper;
  @Autowired MemberService memberService;
  @Autowired SettlementService settlementService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName(
      "[APP-07] (E-31) expireUnanswered는 기한이 지난 APPLIED 지원을 주입된 Clock 시각으로 SYSTEM 취소하고 작업자에게 APPLICATION_EXPIRED를 만들며 취소 건수를 돌려준다")
  void expiresWithClockTime() {
    long poster = MemberFixture.insert(jdbc, encoder, "exp-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "exp-worker@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    long application = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", LONG_AGO);
    NotificationService notifications = mock(NotificationService.class);
    ApplicationService service = service(mapper, notifications);

    List<Long> expired = service.expireUnanswered(service.findExpireTargets(TARGET));

    assertThat(expired).containsExactly(application);
    assertThat(
            jdbc.queryForObject(
                "SELECT canceled_at FROM job_application WHERE id = ?",
                LocalDateTime.class,
                application))
        .isEqualTo(CANCELED_AT);
    verify(notifications)
        .notifyEach(
            NotificationType.APPLICATION_EXPIRED,
            List.of(new NotificationDraft(worker, job, application, "사과 수확 일손", null)));
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) expireUnanswered는 묶음에서 취소한 지원들의 알림을 지원 id 오름차순으로 모아 notifyEach를 한 번만 부르고 받는 회원과 공고를 지원마다 맞춘다")
  void notifiesExpiredApplicationsAtOnce() {
    long poster = MemberFixture.insert(jdbc, encoder, "exp-bulk-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "exp-bulk-worker@farm.com", "USER", "ACTIVE");
    long otherWorker =
        MemberFixture.insert(jdbc, encoder, "exp-bulk-other@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, poster, "OPEN");
    long highJob = JobFixture.insert(jdbc, poster, "OPEN");
    jdbc.update("UPDATE job_post SET title = '배추 정식 일손' WHERE id = ?", highJob);
    long first = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED", LONG_AGO);
    long second = ApplicationFixture.insert(jdbc, lowJob, otherWorker, "APPLIED", LONG_AGO);
    NotificationService notifications = mock(NotificationService.class);
    ApplicationService service = service(mapper, notifications);

    service.expireUnanswered(service.findExpireTargets(TARGET));

    verify(notifications)
        .notifyEach(
            NotificationType.APPLICATION_EXPIRED,
            List.of(
                new NotificationDraft(worker, highJob, first, "배추 정식 일손", null),
                new NotificationDraft(otherWorker, lowJob, second, "사과 수확 일손", null)));
    verifyNoMoreInteractions(notifications);
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) expireUnanswered는 후보 공고를 id 오름차순 목록으로 한 번에 잠그고 그 뒤 지원을 id 오름차순 목록으로 한 번에 잠근 뒤 빈자리를 읽으며 입력 목록 순서가 뒤섞여도 순서를 지키고 한 행씩 잠그지 않는다")
  void locksJobsThenApplicationsInIdOrder() {
    long poster = MemberFixture.insert(jdbc, encoder, "exp-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "exp-worker@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, poster, "OPEN");
    long highJob = JobFixture.insert(jdbc, poster, "OPEN");
    long onHighJob = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED", LONG_AGO);
    long onLowJob = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED", LONG_AGO);
    ApplicationMapper spied = Mockito.spy(mapper);
    ApplicationService service = service(spied, mock(NotificationService.class));
    List<ExpirableApplication> targets = new ArrayList<>(service.findExpireTargets(TARGET));
    Collections.reverse(targets);
    assertThat(targets).extracting(ExpirableApplication::id).containsExactly(onLowJob, onHighJob);

    service.expireUnanswered(targets);

    InOrder inOrder = Mockito.inOrder(jobMapper, spied);
    inOrder.verify(jobMapper).findAvailablePostsForUpdate(List.of(lowJob, highJob));
    inOrder.verify(spied).findAvailableByIdsForUpdate(List.of(onHighJob, onLowJob));
    inOrder.verify(spied).findIdsWithFullDate(List.of(onHighJob, onLowJob));
    verify(jobMapper, never()).findPostForUpdate(any());
    verify(spied, never()).findByIdForUpdate(any());
    verify(spied, never()).findWorkDates(any());
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) expireUnansweredOfJob은 공고를 기다리는 잠금으로 먼저 잠그고 지원을 id 오름차순으로 잠근 뒤 빈자리를 읽으며 주입된 Clock 시각으로 취소하고 알림을 한 번에 만든다")
  void expiresOneJobInLockOrderWithClockTime() {
    long poster = MemberFixture.insert(jdbc, encoder, "exp-one-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "exp-one-worker@farm.com", "USER", "ACTIVE");
    long otherWorker =
        MemberFixture.insert(jdbc, encoder, "exp-one-other@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    long first = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", LONG_AGO);
    long second = ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED", LONG_AGO);
    ApplicationMapper spied = Mockito.spy(mapper);
    NotificationService notifications = mock(NotificationService.class);
    ApplicationService service = service(spied, notifications);
    List<ExpirableApplication> targets = new ArrayList<>(service.findExpireTargets(TARGET));
    Collections.reverse(targets);

    List<Long> expired = service.expireUnansweredOfJob(job, targets);

    assertThat(expired).containsExactly(first, second);
    assertThat(
            jdbc.queryForList(
                "SELECT canceled_at FROM job_application WHERE job_post_id = ?",
                LocalDateTime.class,
                job))
        .containsExactly(CANCELED_AT, CANCELED_AT);
    InOrder inOrder = Mockito.inOrder(jobMapper, spied);
    inOrder.verify(jobMapper).findPostForUpdate(job);
    inOrder.verify(spied).findByIdsForUpdate(List.of(first, second));
    inOrder.verify(spied).findIdsWithFullDate(List.of(first, second));
    verify(jobMapper, never()).findAvailablePostsForUpdate(any());
    verify(notifications)
        .notifyEach(
            NotificationType.APPLICATION_EXPIRED,
            List.of(
                new NotificationDraft(worker, job, first, "사과 수확 일손", null),
                new NotificationDraft(otherWorker, job, second, "사과 수확 일손", null)));
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) 같은 공고에 지원이 둘 이상인 묶음에서 expireUnanswered는 공고 id를 중복 없이 한 번만 잠그고 지원을 모두 취소한다")
  void locksSharedJobOnceAndCancelsAll() {
    long poster =
        MemberFixture.insert(jdbc, encoder, "exp-share-poster@farm.com", "USER", "ACTIVE");
    long worker =
        MemberFixture.insert(jdbc, encoder, "exp-share-worker@farm.com", "USER", "ACTIVE");
    long otherWorker =
        MemberFixture.insert(jdbc, encoder, "exp-share-other@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    long first = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", LONG_AGO);
    long second = ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED", LONG_AGO);
    ApplicationService service = service(mapper, mock(NotificationService.class));

    List<Long> expired = service.expireUnanswered(service.findExpireTargets(TARGET));

    assertThat(expired).containsExactly(first, second);
    assertThat(status(first)).isEqualTo("CANCELED");
    assertThat(status(second)).isEqualTo("CANCELED");
    verify(jobMapper).findAvailablePostsForUpdate(List.of(job));
  }

  @Test
  @DisplayName("[APP-07] (E-31) 잠그지 못한 공고의 지원은 잠그지도 취소하지도 않고 잠근 공고의 지원만 id 오름차순으로 잠가 취소한다")
  void skipsApplicationsOfUnlockedJobs() {
    long poster =
        MemberFixture.insert(jdbc, encoder, "exp-locked-poster@farm.com", "USER", "ACTIVE");
    long worker =
        MemberFixture.insert(jdbc, encoder, "exp-locked-worker@farm.com", "USER", "ACTIVE");
    long otherWorker =
        MemberFixture.insert(jdbc, encoder, "exp-locked-other@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, poster, "OPEN");
    long highJob = JobFixture.insert(jdbc, poster, "OPEN");
    long lowApplication = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED", LONG_AGO);
    long highApplication =
        ApplicationFixture.insert(jdbc, highJob, otherWorker, "APPLIED", LONG_AGO);
    JobPost lowPost = jobMapper.findPostForUpdate(lowJob);
    doReturn(List.of(lowPost))
        .when(jobMapper)
        .findAvailablePostsForUpdate(List.of(lowJob, highJob));
    ApplicationMapper spied = Mockito.spy(mapper);
    NotificationService notifications = mock(NotificationService.class);
    ApplicationService service = service(spied, notifications);
    List<ExpirableApplication> targets = service.findExpireTargets(TARGET);
    try {

      List<Long> expired = service.expireUnanswered(targets);

      assertThat(expired).containsExactly(lowApplication);
      assertThat(status(lowApplication)).isEqualTo("CANCELED");
      assertThat(status(highApplication)).isEqualTo("APPLIED");
      verify(spied).findAvailableByIdsForUpdate(List.of(lowApplication));
      verify(spied).findIdsWithFullDate(List.of(lowApplication));
      verify(notifications)
          .notifyEach(
              NotificationType.APPLICATION_EXPIRED,
              List.of(new NotificationDraft(worker, lowJob, lowApplication, "사과 수확 일손", null)));
      verifyNoMoreInteractions(notifications);
    } finally {
      Mockito.reset(jobMapper);
    }
  }

  @Test
  @DisplayName("[APP-07] (E-31) 묶음의 공고를 모두 잠그지 못하면 expireUnanswered는 빈 목록으로 끝나고 아무것도 바꾸지 않는다")
  void returnsEmptyWhenNoJobLocked() {
    long poster =
        MemberFixture.insert(jdbc, encoder, "exp-all-locked-poster@farm.com", "USER", "ACTIVE");
    long worker =
        MemberFixture.insert(jdbc, encoder, "exp-all-locked-worker@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, poster, "OPEN");
    long highJob = JobFixture.insert(jdbc, poster, "OPEN");
    long lowApplication = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED", LONG_AGO);
    long highApplication = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED", LONG_AGO);
    doReturn(List.of()).when(jobMapper).findAvailablePostsForUpdate(List.of(lowJob, highJob));
    ApplicationMapper spied = Mockito.spy(mapper);
    NotificationService notifications = mock(NotificationService.class);
    ApplicationService service = service(spied, notifications);
    List<ExpirableApplication> targets = service.findExpireTargets(TARGET);
    try {

      List<Long> expired = service.expireUnanswered(targets);

      assertThat(expired).isEmpty();
      assertThat(status(lowApplication)).isEqualTo("APPLIED");
      assertThat(status(highApplication)).isEqualTo("APPLIED");
      verify(spied, never()).findByIdsForUpdate(any());
      verify(spied, never()).findAvailableByIdsForUpdate(any());
      verifyNoMoreInteractions(notifications);
    } finally {
      Mockito.reset(jobMapper);
    }
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) 잠근 뒤 모두 건너뛸 묶음이면 expireUnanswered는 취소하지 않고 알림 초안도 넘기지 않으며 빈 목록을 돌려준다")
  void skipsAllWithoutCancel() {
    long poster = MemberFixture.insert(jdbc, encoder, "exp-skip-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "exp-skip-worker@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    long application = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", LONG_AGO);
    ApplicationMapper spied = Mockito.spy(mapper);
    NotificationService notifications = mock(NotificationService.class);
    ApplicationService service = service(spied, notifications);
    List<ExpirableApplication> targets = service.findExpireTargets(TARGET);
    jdbc.update("UPDATE job_application SET status = 'ACCEPTED' WHERE id = ?", application);

    List<Long> expired = service.expireUnanswered(targets);

    assertThat(expired).isEmpty();
    assertThat(status(application)).isEqualTo("ACCEPTED");
    verify(spied, never()).cancel(any(), any(), any(), any(), any());
    verify(notifications).notifyEach(NotificationType.APPLICATION_EXPIRED, List.of());
    verifyNoMoreInteractions(notifications);
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) findExpireTargets는 고른 날짜 중 하나라도 가득 찬 날짜가 있는 대기 지원을 빼고 자리가 있는 지원만 id 오름차순으로 돌려준다")
  void findTargetsExcludesWaitingApplications() {
    long poster = MemberFixture.insert(jdbc, encoder, "exp-wait-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "exp-wait-worker@farm.com", "USER", "ACTIVE");
    long otherWorker =
        MemberFixture.insert(jdbc, encoder, "exp-wait-other@farm.com", "USER", "ACTIVE");
    long thirdWorker =
        MemberFixture.insert(jdbc, encoder, "exp-wait-third@farm.com", "USER", "ACTIVE");
    LocalDate fullDate = TARGET.plusDays(1);
    LocalDate freeDate = TARGET.plusDays(2);
    long job =
        JobFixture.insert(
            jdbc, poster, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(fullDate, freeDate));
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        job,
        fullDate);
    long waiting =
        ApplicationFixture.insert(
            jdbc, job, worker, "APPLIED", LONG_AGO, List.of(fullDate, freeDate));
    long freeForOther =
        ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED", LONG_AGO, List.of(freeDate));
    long freeForThird =
        ApplicationFixture.insert(jdbc, job, thirdWorker, "APPLIED", LONG_AGO, List.of(freeDate));

    List<ExpirableApplication> targets =
        service(mapper, mock(NotificationService.class)).findExpireTargets(TARGET);

    assertThat(targets)
        .extracting(ExpirableApplication::id)
        .containsExactly(freeForOther, freeForThird)
        .doesNotContain(waiting);
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) 조회한 뒤 잠그기 전에 날짜가 가득 찬 지원과 이미 ACCEPTED·CANCELED가 된 지원은 취소하지 않고 알림도 만들지 않으며 취소 목록에 넣지 않는다")
  void rechecksAfterLocking() {
    long poster =
        MemberFixture.insert(jdbc, encoder, "exp-recheck-poster@farm.com", "USER", "ACTIVE");
    long worker =
        MemberFixture.insert(jdbc, encoder, "exp-recheck-worker@farm.com", "USER", "ACTIVE");
    LocalDate date = TARGET.plusDays(1);
    long filledJob =
        JobFixture.insert(jdbc, poster, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(date));
    long filled = ApplicationFixture.insert(jdbc, filledJob, worker, "APPLIED", LONG_AGO);
    long acceptedJob =
        JobFixture.insert(jdbc, poster, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(date));
    long accepted = ApplicationFixture.insert(jdbc, acceptedJob, worker, "APPLIED", LONG_AGO);
    long canceledJob =
        JobFixture.insert(jdbc, poster, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(date));
    long canceled = ApplicationFixture.insert(jdbc, canceledJob, worker, "APPLIED", LONG_AGO);
    long freeJob =
        JobFixture.insert(jdbc, poster, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(date));
    long free = ApplicationFixture.insert(jdbc, freeJob, worker, "APPLIED", LONG_AGO);
    NotificationService notifications = mock(NotificationService.class);
    ApplicationService service = service(mapper, notifications);
    List<ExpirableApplication> targets = service.findExpireTargets(TARGET);
    assertThat(targets)
        .extracting(ExpirableApplication::id)
        .contains(filled, accepted, canceled, free);

    jdbc.update("UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ?", filledJob);
    jdbc.update("UPDATE job_application SET status = 'ACCEPTED' WHERE id = ?", accepted);
    jdbc.update(
        "UPDATE job_application SET status = 'CANCELED', canceled_by = 'APPLICANT' WHERE id = ?",
        canceled);

    List<Long> expired = service.expireUnanswered(targets);

    assertThat(expired).containsExactly(free);
    assertThat(status(filled)).isEqualTo("APPLIED");
    assertThat(status(accepted)).isEqualTo("ACCEPTED");
    assertThat(status(canceled)).isEqualTo("CANCELED");
    assertThat(status(free)).isEqualTo("CANCELED");
    verify(notifications)
        .notifyEach(
            NotificationType.APPLICATION_EXPIRED,
            List.of(new NotificationDraft(worker, freeJob, free, "사과 수확 일손", null)));
    verifyNoMoreInteractions(notifications);
  }

  private String status(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private ApplicationService service(
      ApplicationMapper applicationMapper, NotificationService notificationService) {
    return new ApplicationService(
        applicationMapper,
        jobService,
        memberService,
        settlementService,
        notificationService,
        mock(ApplicationBackfillService.class),
        new StaticListableBeanFactory(Map.of()).getBeanProvider(MemberBlockPolicy.class),
        new ApplicationItemConverter(),
        TransactionOperations.withoutTransaction(),
        FIXED);
  }
}
