package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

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
import java.time.LocalDateTime;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Transactional
class ApplicationCancelAppliedBetweenServiceTest extends IntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-03-25T01:02:03Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2031, 3, 25, 10, 2, 3);

  @Autowired ApplicationMapper mapper;
  @Autowired JobService jobService;
  @Autowired MemberService memberService;
  @Autowired SettlementService settlementService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName(
      "[RPT-06] (E-11) cancelAppliedBetween은 두 회원이 서로의 공고에 낸 APPLIED 지원만 주입된 Clock 시각으로 SYSTEM 취소하고 취소 건수를 돌려준다")
  void cancelsAppliedBetweenTwoMembersWithClockTime() {
    long low = MemberFixture.insert(jdbc, encoder, "cab-low@farm.com", "USER", "ACTIVE");
    long high = MemberFixture.insert(jdbc, encoder, "cab-high@farm.com", "USER", "ACTIVE");
    long third = MemberFixture.insert(jdbc, encoder, "cab-third@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, low, "OPEN");
    long highJob1 = JobFixture.insert(jdbc, high, "OPEN");
    long highJob2 = JobFixture.insert(jdbc, high, "CLOSED");
    long thirdJob = JobFixture.insert(jdbc, third, "OPEN");
    long lowToHigh1 = ApplicationFixture.insert(jdbc, highJob1, low, "APPLIED");
    long lowToHigh2 = ApplicationFixture.insert(jdbc, highJob2, low, "APPLIED");
    long highToLow = ApplicationFixture.insert(jdbc, lowJob, high, "APPLIED");
    long lowToThird = ApplicationFixture.insert(jdbc, thirdJob, low, "APPLIED");
    long highToThird = ApplicationFixture.insert(jdbc, thirdJob, high, "APPLIED");
    long thirdToLow = ApplicationFixture.insert(jdbc, lowJob, third, "APPLIED");
    long thirdToHigh = ApplicationFixture.insert(jdbc, highJob1, third, "APPLIED");

    int canceled = service().cancelAppliedBetween(low, high);

    assertThat(canceled).isEqualTo(3);
    for (long id : new long[] {lowToHigh1, lowToHigh2, highToLow}) {
      assertThat(
              jdbc.queryForMap(
                  "SELECT status, canceled_by, canceled_at, cancel_reason FROM job_application"
                      + " WHERE id = ?",
                  id))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM")
          .containsEntry("canceled_at", CANCELED_AT)
          .containsEntry("cancel_reason", null);
    }
    for (long id : new long[] {lowToThird, highToThird, thirdToLow, thirdToHigh}) {
      assertThat(status(id)).isEqualTo("APPLIED");
    }
  }

  @Test
  @DisplayName("[RPT-06] (E-11) 두 회원 모두 공고가 없으면 cancelAppliedBetween은 0을 돌려주고 오류가 없다")
  void worksWithoutJobs() {
    long low = MemberFixture.insert(jdbc, encoder, "cab-low@farm.com", "USER", "ACTIVE");
    long high = MemberFixture.insert(jdbc, encoder, "cab-high@farm.com", "USER", "ACTIVE");
    long third = MemberFixture.insert(jdbc, encoder, "cab-third@farm.com", "USER", "ACTIVE");
    long lowToThird =
        ApplicationFixture.insert(jdbc, JobFixture.insert(jdbc, third, "OPEN"), low, "APPLIED");

    int canceled = service().cancelAppliedBetween(low, high);

    assertThat(canceled).isZero();
    assertThat(status(lowToThird)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName(
      "[RPT-06] (E-11) cancelAppliedBetween은 방향별 수집 순서와 지원 id 순서가 달라도 대상 지원 행을 합친 id 오름차순 목록으로 한 번에 잠근다")
  void locksTargetApplicationsInIdOrder() {
    long low = MemberFixture.insert(jdbc, encoder, "cab-low@farm.com", "USER", "ACTIVE");
    long high = MemberFixture.insert(jdbc, encoder, "cab-high@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, low, "OPEN");
    long highJob1 = JobFixture.insert(jdbc, high, "OPEN");
    long highJob2 = JobFixture.insert(jdbc, high, "OPEN");
    long highToLow = ApplicationFixture.insert(jdbc, lowJob, high, "APPLIED");
    long lowToHigh2 = ApplicationFixture.insert(jdbc, highJob2, low, "APPLIED");
    long lowToHigh1 = ApplicationFixture.insert(jdbc, highJob1, low, "APPLIED");
    ApplicationMapper spied = Mockito.spy(mapper);

    serviceOver(spied).cancelAppliedBetween(low, high);

    verify(spied).findByIdsForUpdate(List.of(highToLow, lowToHigh2, lowToHigh1));
    verify(spied, never()).findByIdForUpdate(any());
  }

  private String status(long id) {
    return jdbc.queryForObject("SELECT status FROM job_application WHERE id = ?", String.class, id);
  }

  private ApplicationService service() {
    return serviceOver(mapper);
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
