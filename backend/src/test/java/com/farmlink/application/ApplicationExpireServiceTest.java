package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.member.service.MemberService;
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

    int expired = service(mapper, notifications).expireUnanswered(TARGET);

    assertThat(expired).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT canceled_at FROM job_application WHERE id = ?",
                LocalDateTime.class,
                application))
        .isEqualTo(CANCELED_AT);
    verify(notifications)
        .notify(worker, NotificationType.APPLICATION_EXPIRED, job, application, "사과 수확 일손");
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) expireUnanswered는 후보 공고를 id 오름차순으로 모두 잠근 뒤 지원 id와 공고 id 순서가 엇갈려도 지원 행을 id 오름차순으로 한 행씩 잠근다")
  void locksJobsThenApplicationsInIdOrder() {
    long poster = MemberFixture.insert(jdbc, encoder, "exp-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "exp-worker@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, poster, "OPEN");
    long highJob = JobFixture.insert(jdbc, poster, "OPEN");
    long onHighJob = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED", LONG_AGO);
    long onLowJob = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED", LONG_AGO);
    ApplicationMapper spied = Mockito.spy(mapper);

    service(spied, mock(NotificationService.class)).expireUnanswered(TARGET);

    InOrder inOrder = Mockito.inOrder(jobMapper, spied);
    inOrder.verify(jobMapper).findPostForUpdate(lowJob);
    inOrder.verify(jobMapper).findPostForUpdate(highJob);
    inOrder.verify(spied).findByIdForUpdate(onHighJob);
    inOrder.verify(spied).findByIdForUpdate(onLowJob);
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
