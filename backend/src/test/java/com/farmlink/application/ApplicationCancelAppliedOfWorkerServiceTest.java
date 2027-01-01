package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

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
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Transactional
class ApplicationCancelAppliedOfWorkerServiceTest extends IntegrationTestBase {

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
      "[MEM-04] (E-15) cancelAppliedOfWorker는 그 회원이 작업자로 낸 APPLIED 지원만 SYSTEM 취소하고 주입된 Clock 시각을 canceled_at에 기록한다")
  void cancelsOnlyAppliedOfWorkerWithClockTime() {
    long posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    long otherId = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long jobA = JobFixture.insert(jdbc, posterId, "OPEN");
    long jobB = JobFixture.insert(jdbc, posterId, "OPEN");
    long workerOwnJob = JobFixture.insert(jdbc, workerId, "OPEN");
    long applied = ApplicationFixture.insert(jdbc, jobA, workerId, "APPLIED");
    long accepted = ApplicationFixture.insert(jdbc, jobB, workerId, "ACCEPTED");
    long othersApplied = ApplicationFixture.insert(jdbc, jobA, otherId, "APPLIED");
    long intoWorkersJob = ApplicationFixture.insert(jdbc, workerOwnJob, otherId, "APPLIED");

    int canceled = service().cancelAppliedOfWorker(workerId);

    assertThat(canceled).isEqualTo(1);
    assertThat(
            jdbc.queryForMap(
                "SELECT status, canceled_by, canceled_at, cancel_reason FROM job_application"
                    + " WHERE id = ?",
                applied))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM")
        .containsEntry("canceled_at", CANCELED_AT)
        .containsEntry("cancel_reason", null);
    assertThat(status(accepted)).isEqualTo("ACCEPTED");
    assertThat(status(othersApplied)).isEqualTo("APPLIED");
    assertThat(status(intoWorkersJob)).isEqualTo("APPLIED");
  }

  private String status(long id) {
    return jdbc.queryForObject("SELECT status FROM job_application WHERE id = ?", String.class, id);
  }

  private ApplicationService service() {
    return new ApplicationService(
        mapper,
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
