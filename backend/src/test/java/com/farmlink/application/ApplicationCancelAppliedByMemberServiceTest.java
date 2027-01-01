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
class ApplicationCancelAppliedByMemberServiceTest extends IntegrationTestBase {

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
      "[MEM-06] (E-05) cancelAppliedByMember는 그 회원이 작업자로 낸 APPLIED 지원과 그 회원 공고의 APPLIED 지원만 주입된 Clock 시각으로 SYSTEM 취소하고 취소 건수를 돌려준다")
  void cancelsAppliedOfWorkerAndOnOwnJobsWithClockTime() {
    long member = MemberFixture.insert(jdbc, encoder, "member@farm.com", "USER", "ACTIVE");
    long other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long third = MemberFixture.insert(jdbc, encoder, "third@farm.com", "USER", "ACTIVE");
    long otherJob = JobFixture.insert(jdbc, other, "OPEN");
    long ownJob1 = JobFixture.insert(jdbc, member, "OPEN");
    long ownJob2 = JobFixture.insert(jdbc, member, "CLOSED");
    long asWorker = ApplicationFixture.insert(jdbc, otherJob, member, "APPLIED");
    long onOwn1 = ApplicationFixture.insert(jdbc, ownJob1, other, "APPLIED");
    long onOwn2 = ApplicationFixture.insert(jdbc, ownJob2, third, "APPLIED");
    long acceptedAsWorker =
        ApplicationFixture.insert(jdbc, JobFixture.insert(jdbc, third, "OPEN"), member, "ACCEPTED");
    long acceptedOnOwn = ApplicationFixture.insert(jdbc, ownJob1, third, "ACCEPTED");
    long unrelated = ApplicationFixture.insert(jdbc, otherJob, third, "APPLIED");

    int canceled = service().cancelAppliedByMember(member);

    assertThat(canceled).isEqualTo(3);
    for (long id : new long[] {asWorker, onOwn1, onOwn2}) {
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
    assertThat(status(acceptedAsWorker)).isEqualTo("ACCEPTED");
    assertThat(status(acceptedOnOwn)).isEqualTo("ACCEPTED");
    assertThat(status(unrelated)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[MEM-06] (E-05) 공고가 없는 회원에게 cancelAppliedByMember를 부르면 작업자로 낸 지원만 취소하고 오류가 없다")
  void worksWithoutOwnJobs() {
    long member = MemberFixture.insert(jdbc, encoder, "member@farm.com", "USER", "ACTIVE");
    long other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long asWorker =
        ApplicationFixture.insert(jdbc, JobFixture.insert(jdbc, other, "OPEN"), member, "APPLIED");

    int canceled = service().cancelAppliedByMember(member);

    assertThat(canceled).isEqualTo(1);
    assertThat(status(asWorker)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName(
      "[MEM-06] (E-05) cancelAppliedByMember는 공고 순서와 지원 id 순서가 달라도 대상 지원 행을 합친 id 오름차순 목록으로 한 번에 잠근다")
  void locksTargetApplicationsInIdOrder() {
    long member = MemberFixture.insert(jdbc, encoder, "member@farm.com", "USER", "ACTIVE");
    long other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long otherJob = JobFixture.insert(jdbc, other, "OPEN");
    long ownJob1 = JobFixture.insert(jdbc, member, "OPEN");
    long ownJob2 = JobFixture.insert(jdbc, member, "OPEN");
    long onOwn2 = ApplicationFixture.insert(jdbc, ownJob2, other, "APPLIED");
    long asWorker = ApplicationFixture.insert(jdbc, otherJob, member, "APPLIED");
    long onOwn1 = ApplicationFixture.insert(jdbc, ownJob1, other, "APPLIED");
    ApplicationMapper spied = Mockito.spy(mapper);

    serviceOver(spied).cancelAppliedByMember(member);

    verify(spied).findByIdsForUpdate(List.of(onOwn2, asWorker, onOwn1));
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
