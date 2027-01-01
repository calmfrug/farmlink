package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(OutputCaptureExtension.class)
class ApplicationBackfillAheadTest extends SpyBeansIntegrationTestBase {

  private static final int ROUNDS = 10;
  private static final String RELOCK_LOG = "대기자 전원을 잠가 다시 취소합니다";
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime FIRST = LocalDateTime.of(2031, 3, 20, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private long posterId;
  private long aId;
  private long bId;
  private long cId;
  private LocalDate d1;
  private LocalDate d2;
  private LocalDate d3;
  private MockHttpSession poster;
  private MockHttpSession workerA;
  private MockHttpSession workerB;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    LocalDate today = LocalDate.now(clock);
    d1 = today.plusDays(2);
    d2 = today.plusDays(3);
    d3 = today.plusDays(4);
    posterId = member("ah-poster@farm.com");
    aId = member("ah-a@farm.com");
    bId = member("ah-b@farm.com");
    cId = member("ah-c@farm.com");
    MemberFixture.insert(jdbc, encoder, "ah-admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("ah-poster@farm.com");
    workerA = login("ah-a@farm.com");
    workerB = login("ah-b@farm.com");
    admin = login("ah-admin@farm.com");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN (SELECT id FROM member WHERE email LIKE"
            + " 'ah-%@farm.com') OR admin_id IN (SELECT id FROM member WHERE email LIKE"
            + " 'ah-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'ah-%@farm.com'");
  }

  @ParameterizedTest
  @ValueSource(ints = {3, 3000})
  @DisplayName(
      "[APP-05] 첫 대기자가 승계될 수 있으면 대기자가 3명이든 3,000명이든 취소가 잠근 회원은 첫 대기자(FOR UPDATE)와 당사자 둘뿐이고 잠근 지원은 둘이다")
  void locksOnlyFirstWaitingMember(int waiting, CapturedOutput output) {
    long jobId = job(1, d1);
    long a = accepted(jobId, aId, d1);
    List<Long> waiters = manyWaiting(jobId, waiting);

    Locks locks = locksOfCancel(jobId, a);

    assertThat(locks.exclusiveMembers()).containsExactly(waiters.getFirst());
    assertThat(locks.members()).containsExactlyInAnyOrder(waiters.getFirst(), aId, posterId);
    assertThat(locks.applications()).isEqualTo(2);
    assertThat(locks.acceptedApplicants()).containsExactly(waiters.getFirst());
    assertThat(output.getOut()).doesNotContain(RELOCK_LOG);
  }

  @Test
  @DisplayName(
      "[APP-05] 앞쪽 대기자 둘이 같은 날 다른 근무가 있어 건너뛰면 그 둘과 승계된 셋째까지 세 명만 FOR UPDATE로 잠그고 뒤 대기자의 회원은 잠그지 않는다")
  void locksSkippedWaitingAhead() {
    long jobId = job(1, d1);
    long a = accepted(jobId, aId, d1);
    List<Long> waiters = manyWaiting(jobId, 6);
    long otherJob = job(3, d1);
    waiters.subList(0, 2).forEach(id -> accepted(otherJob, id, d1));

    Locks locks = locksOfCancel(jobId, a);

    assertThat(locks.exclusiveMembers()).containsExactlyElementsOf(waiters.subList(0, 3));
    assertThat(locks.members())
        .containsExactlyInAnyOrder(waiters.get(0), waiters.get(1), waiters.get(2), aId, posterId);
    assertThat(locks.applications()).isEqualTo(4);
    assertThat(locks.acceptedApplicants()).containsExactly(waiters.get(2));
  }

  @Test
  @DisplayName("[APP-05] 미리 계산한 첫 대기자가 잠기기 전에 같은 날 다른 공고에 수락되면 대기자 전원을 잠가 다시 취소하고 다음 대기자가 승계된다")
  void nextWaitingBackfillsWhenFirstIsAcceptedElsewhere(CapturedOutput output) throws Exception {
    long jobId = job(1, d1);
    long a = accepted(jobId, aId, d1);
    long b = applied(jobId, bId, FIRST, d1);
    long c = applied(jobId, cId, FIRST.plusHours(1), d1);
    long otherApplication = applied(job(1, d1), bId, FIRST, d1);
    AtomicReference<String> interference =
        beforeFirstMemberLock(call("accept", otherApplication, poster));

    String cancelResult = call("cancel", a, workerA).call();

    assertThat(interference.get()).isEqualTo("200");
    assertBackfilledAfterRelock(cancelResult, jobId, a, c, output);
    assertThat(statusOf(b)).isEqualTo("APPLIED");
    assertThat(statusOf(otherApplication)).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName("[APP-05] 미리 계산한 첫 대기자가 잠기기 전에 정지되면 대기자 전원을 잠가 다시 취소하고 다음 대기자가 승계된다")
  void nextWaitingBackfillsWhenFirstIsSuspended(CapturedOutput output) throws Exception {
    long jobId = job(1, d1);
    long a = accepted(jobId, aId, d1);
    long b = applied(jobId, bId, FIRST, d1);
    long c = applied(jobId, cId, FIRST.plusHours(1), d1);
    AtomicReference<String> interference = beforeFirstMemberLock(suspend(bId));

    String cancelResult = call("cancel", a, workerA).call();

    assertThat(interference.get()).isEqualTo("200");
    assertBackfilledAfterRelock(cancelResult, jobId, a, c, output);
    assertThat(statusOf(b)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName("[APP-05] 미리 계산한 첫 대기자의 지원이 잠기기 전에 차단으로 취소되면 대기자 전원을 잠가 다시 취소하고 다음 대기자가 승계된다")
  void nextWaitingBackfillsWhenFirstApplicationIsCanceled(CapturedOutput output) throws Exception {
    long jobId = job(1, d1);
    long a = accepted(jobId, aId, d1);
    long b = applied(jobId, bId, FIRST, d1);
    long c = applied(jobId, cId, FIRST.plusHours(1), d1);
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    AtomicReference<String> interference =
        beforeFirstMemberLock(() ->
            tx.execute(status -> applicationService.cancelAppliedBetween(posterId, bId))
                .toString());

    String cancelResult = call("cancel", a, workerA).call();

    assertThat(interference.get()).isEqualTo("1");
    assertBackfilledAfterRelock(cancelResult, jobId, a, c, output);
    assertThat(statusOf(b)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName("[APP-05] 같은 날 다른 근무로 건너뛰려던 첫 대기자가 잠기기 전에 그 근무를 취소하면 다시 실행하지 않고 첫 대기자가 승계된다")
  void skippedFirstWaitingBackfillsWhenItsWorkIsCanceled(CapturedOutput output) throws Exception {
    long jobId = job(1, d1);
    long a = accepted(jobId, aId, d1);
    long b = applied(jobId, bId, FIRST, d1);
    long c = applied(jobId, cId, FIRST.plusHours(1), d1);
    long otherApplication = accepted(job(3, d1), bId, d1);
    AtomicReference<String> interference =
        beforeFirstMemberLock(call("cancel", otherApplication, workerB));

    String cancelResult = call("cancel", a, workerA).call();

    assertThat(interference.get()).isEqualTo("200");
    assertThat(cancelResult).isEqualTo("200");
    assertThat(statusOf(b)).isEqualTo("ACCEPTED");
    assertThat(statusOf(c)).isEqualTo("APPLIED");
    assertThat(acceptedCounts(jobId)).containsExactly(1);
    assertThat(output.getOut()).doesNotContain(RELOCK_LOG);
  }

  @Test
  @DisplayName("[APP-05] 앞 대기자의 승계로 다른 날짜가 차서 미리 계산한 둘째가 밀리면 첫 실행을 되돌리고 대기자 전원을 잠가 다시 취소해 셋째가 승계된다")
  void relocksWhenEarlierBackfillFillsAnotherDate(CapturedOutput output) throws Exception {
    long jobId = job(1, d1, d2, d3);
    long a = accepted(jobId, aId, d1, d2);
    long b = applied(jobId, bId, FIRST, d1, d3);
    long c = applied(jobId, cId, FIRST.plusHours(1), d2, d3);
    long eId = member("ah-e@farm.com");
    long e = applied(jobId, eId, FIRST.plusHours(2), d2);

    String cancelResult = call("cancel", a, workerA).call();

    assertThat(cancelResult).isEqualTo("200");
    assertThat(List.of(statusOf(a), statusOf(b), statusOf(c), statusOf(e)))
        .containsExactly("CANCELED", "ACCEPTED", "APPLIED", "ACCEPTED");
    assertThat(acceptedCounts(jobId)).containsExactly(1, 1, 1);
    assertThat(notificationTypes(bId)).containsExactly("BACKFILL_ACCEPTED_TO_WORKER");
    assertThat(notificationTypes(eId)).containsExactly("BACKFILL_ACCEPTED_TO_WORKER");
    assertThat(notificationTypes(posterId))
        .containsExactlyInAnyOrder("APPLICATION_CANCELED_BY_WORKER", "BACKFILL_ACCEPTED_TO_POSTER");
    assertThat(relocks(output)).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[APP-05] (E-28) 서로의 공고 맨 앞에서 기다리는 두 작업자가 수락된 지원을 동시에 취소하면(반복) 뒤에 다른 대기자가 있어도 교착 없이 둘 다 200이고 공고마다 한 명이 승계되며 둘 중 한 명은 상대의 공고에 승계된다")
  void crossedCancelsWithWaitingBehind() throws Exception {
    long dId = member("ah-d@farm.com");
    long eId = member("ah-e@farm.com");
    for (int round = 0; round < ROUNDS; round++) {
      LocalDate date = d1.plusDays(round);
      long jobOfA = job(1, date);
      long jobOfB = job(1, date);
      long a = accepted(jobOfA, aId, date);
      long b = accepted(jobOfB, bId, date);
      long aWaiting = applied(jobOfB, aId, FIRST, date);
      long bWaiting = applied(jobOfA, bId, FIRST, date);
      long behindB = applied(jobOfA, dId, FIRST.plusHours(1), date);
      long behindA = applied(jobOfB, eId, FIRST.plusHours(1), date);

      List<String> results = race(call("cancel", a, workerA), call("cancel", b, workerB));

      assertThat(results).containsExactly("200", "200");
      assertThat(List.of(statusOf(a), statusOf(b))).containsOnly("CANCELED");
      assertThat(List.of(statusOf(aWaiting), statusOf(bWaiting)))
          .containsExactlyInAnyOrder("ACCEPTED", "APPLIED");
      assertThat(List.of(statusOf(bWaiting), statusOf(behindB)))
          .containsExactlyInAnyOrder("ACCEPTED", "APPLIED");
      assertThat(List.of(statusOf(aWaiting), statusOf(behindA)))
          .containsExactlyInAnyOrder("ACCEPTED", "APPLIED");
    }
  }

  private void assertBackfilledAfterRelock(
      String cancelResult, long jobId, long canceled, long backfilled, CapturedOutput output) {
    assertThat(cancelResult).isEqualTo("200");
    assertThat(statusOf(canceled)).isEqualTo("CANCELED");
    assertThat(statusOf(backfilled)).isEqualTo("ACCEPTED");
    assertThat(acceptedCounts(jobId)).containsExactly(1);
    assertThat(notificationTypes(posterId))
        .filteredOn(type -> type.startsWith("BACKFILL"))
        .containsExactly("BACKFILL_ACCEPTED_TO_POSTER");
    assertThat(relocks(output)).isEqualTo(1);
  }

  private static int relocks(CapturedOutput output) {
    return output.getOut().split(RELOCK_LOG, -1).length - 1;
  }

  private AtomicReference<String> beforeFirstMemberLock(Callable<String> interference) {
    AtomicReference<String> result = new AtomicReference<>();
    AtomicBoolean done = new AtomicBoolean();
    Answer<Object> answer =
        invocation -> {
          if (done.compareAndSet(false, true)) {
            try (var executor = Executors.newSingleThreadExecutor()) {
              result.set(executor.submit(interference).get());
            }
          }
          return mockingDetails(invocation.getMock())
              .getMockCreationSettings()
              .getDefaultAnswer()
              .answer(invocation);
        };
    doAnswer(answer).when(memberMapper).lockRowsForUpdateOrderById(any());
    doAnswer(answer).when(memberMapper).lockRowsForShareOrderById(any());
    return result;
  }

  private Locks locksOfCancel(long jobId, long applicationId) {
    return new TransactionTemplate(transactionManager)
        .execute(status -> {
          status.setRollbackOnly();
          applicationService.cancel(applicationId, aId, null);
          long connectionId = jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class);
          return new Locks(
              lockedIds(connectionId, "member", "X%"),
              lockedIds(connectionId, "member", "%"),
              lockedIds(connectionId, "job_application", "X%").size(),
              jdbc.queryForList(
                  "SELECT applicant_id FROM job_application WHERE job_post_id = ?"
                      + " AND status = 'ACCEPTED' ORDER BY id",
                  Long.class,
                  jobId));
        });
  }

  private static List<Long> lockedIds(long connectionId, String table, String lockMode) {
    JdbcTemplate root =
        new JdbcTemplate(
            new DriverManagerDataSource(
                IntegrationTestBase.jdbcUrl(), "root", IntegrationTestBase.dbPassword()));
    return root.queryForList(
        "SELECT CAST(l.LOCK_DATA AS UNSIGNED) FROM performance_schema.data_locks l"
            + " JOIN performance_schema.threads t ON t.THREAD_ID = l.THREAD_ID"
            + " WHERE t.PROCESSLIST_ID = ? AND l.OBJECT_SCHEMA = 'farmlink' AND l.OBJECT_NAME = ?"
            + " AND l.LOCK_TYPE = 'RECORD' AND l.INDEX_NAME = 'PRIMARY' AND l.LOCK_MODE LIKE ?"
            + " ORDER BY 1",
        Long.class,
        connectionId,
        table,
        lockMode);
  }

  private List<Long> manyWaiting(long jobId, int count) {
    MemberFixture.insertMany(jdbc, "ah-w", count, "ACTIVE");
    jdbc.update(
        "INSERT INTO job_application (job_post_id, applicant_id, status, applied_at)"
            + " SELECT ?, id, 'APPLIED', '2031-03-20 09:00:00' FROM member"
            + " WHERE email LIKE 'ah-w%' ORDER BY id",
        jobId);
    jdbc.update(
        "INSERT INTO job_application_date (application_id, work_date)"
            + " SELECT id, ? FROM job_application WHERE job_post_id = ? AND status = 'APPLIED'",
        d1,
        jobId);
    return jdbc.queryForList(
        "SELECT applicant_id FROM job_application WHERE job_post_id = ? AND status = 'APPLIED'"
            + " ORDER BY applied_at, id",
        Long.class,
        jobId);
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
  }

  private long job(int headcount, LocalDate... dates) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(dates));
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, jobId);
    return jobId;
  }

  private long accepted(long jobId, long workerId, LocalDate... dates) {
    long id = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED", List.of(dates));
    jdbc.update(
        "UPDATE job_application SET accepted_at = '2031-03-25 10:00:00', decided_at ="
            + " '2031-03-25 10:00:00' WHERE id = ?",
        id);
    for (LocalDate date : dates) {
      WorkScheduleFixture.pending(jdbc, id, workerId, date);
      jdbc.update(
          "UPDATE job_post_date SET accepted_count = accepted_count + 1"
              + " WHERE job_post_id = ? AND work_date = ?",
          jobId,
          date);
    }
    return id;
  }

  private long applied(long jobId, long workerId, LocalDateTime appliedAt, LocalDate... dates) {
    return ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", appliedAt, List.of(dates));
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private List<Integer> acceptedCounts(long jobId) {
    return jdbc.queryForList(
        "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
        Integer.class,
        jobId);
  }

  private List<String> notificationTypes(long memberId) {
    return jdbc.queryForList(
        "SELECT type FROM notification WHERE member_id = ? ORDER BY id", String.class, memberId);
  }

  @SafeVarargs
  private List<String> race(Callable<String>... calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(calls.length)) {
      List<Future<String>> futures = new ArrayList<>();
      for (Callable<String> call : calls) {
        futures.add(
            executor.submit(() -> {
              start.await();
              return call.call();
            }));
      }
      start.countDown();
      List<String> results = new ArrayList<>();
      for (Future<String> future : futures) {
        results.add(future.get());
      }
      return results;
    }
  }

  private Callable<String> call(String action, long applicationId, MockHttpSession session) {
    return () ->
        result(withToken(post("/api/applications/{id}/" + action, applicationId)).session(session));
  }

  private Callable<String> suspend(long memberId) {
    return () ->
        result(
            withToken(post("/api/admin/members/" + memberId + "/suspend"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}"));
  }

  private String result(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
      throws Exception {
    var response = mockMvc.perform(request).andReturn().getResponse();
    return response.getStatus() == 200
        ? "200"
        : response.getStatus() + " " + response.getContentAsString();
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }

  private record Locks(
      List<Long> exclusiveMembers,
      List<Long> members,
      int applications,
      List<Long> acceptedApplicants) {}
}
