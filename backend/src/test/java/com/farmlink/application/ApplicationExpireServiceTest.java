package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.block.MemberBlockPolicy;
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
      "[APP-07] (E-31) expireUnanswered는 후보 공고를 id 오름차순으로 모두 잠근 뒤 지원 id와 공고 id 순서가 엇갈리고 입력 목록 순서가 뒤섞여도 지원 행을 id 오름차순으로 한 행씩 잠근다")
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
    inOrder.verify(jobMapper).findPostForUpdate(lowJob);
    inOrder.verify(jobMapper).findPostForUpdate(highJob);
    inOrder.verify(spied).findByIdForUpdate(onHighJob);
    inOrder.verify(spied).findByIdForUpdate(onLowJob);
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
        FIXED);
  }
}
