package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationBackfillApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime EARLY = LocalDateTime.of(2031, 3, 20, 9, 0);
  private static final LocalDateTime LATE = LocalDateTime.of(2031, 3, 21, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long aId;
  private long bId;
  private long cId;
  private LocalDate today;
  private LocalDate d1;
  private LocalDate d2;
  private MockHttpSession poster;
  private MockHttpSession workerA;
  private MockHttpSession workerB;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    d1 = today.plusDays(2);
    d2 = today.plusDays(3);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    aId = MemberFixture.insert(jdbc, encoder, "a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "c@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
    workerA = login("a@farm.com");
    workerB = login("b@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[APP-05] (E-28) 작업자가 가득 찬 공고의 ACCEPTED 지원을 취소하면 대기 지원이 ACCEPTED가 되고 근무가 PENDING으로 생기며 공고는 CLOSED 그대로다")
  void workerCancelBackfills() throws Exception {
    long jobId = job(1, d1, d2);
    long a = acceptedOn(jobId, aId, d1, d2);
    long b = applied(jobId, bId, EARLY, d1, d2);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(statusOf(a)).isEqualTo("CANCELED");
    assertThat(canceledByOf(a)).isEqualTo("APPLICANT");
    assertThat(statusOf(b)).isEqualTo("ACCEPTED");
    assertThat(schedules(b)).hasSize(2);
    assertThat(schedules(b))
        .allSatisfy(row -> {
          assertThat(row).containsEntry("attendance", "PENDING");
          assertThat((String) row.get("checkin_code")).matches("\\d{6}");
        });
    assertThat(acceptedCounts(jobId)).containsExactly(1, 1);
    assertThat(jobStatus(jobId)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName("[APP-05] (E-28) 구인자가 ACCEPTED 지원을 취소해도 대기 지원이 같은 결과로 ACCEPTED가 된다")
  void posterCancelBackfills() throws Exception {
    long jobId = job(1, d1, d2);
    long a = acceptedOn(jobId, aId, d1, d2);
    long b = applied(jobId, bId, EARLY, d1, d2);

    cancel(a, poster).andExpect(status().isOk());

    assertThat(canceledByOf(a)).isEqualTo("POSTER");
    assertThat(statusOf(b)).isEqualTo("ACCEPTED");
    assertThat(schedules(b)).hasSize(2);
    assertThat(acceptedCounts(jobId)).containsExactly(1, 1);
    assertThat(jobStatus(jobId)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName("[APP-05] 자리 1개가 난 날짜를 고른 대기 지원 둘 중 지원 시각이 빠른 쪽만 ACCEPTED가 된다")
  void earlierAppliedWins() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);
    long c = applied(jobId, cId, LATE, d1);
    long b = applied(jobId, bId, EARLY, d1);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(statusOf(b)).isEqualTo("ACCEPTED");
    assertThat(statusOf(c)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-05] 지원 시각이 같으면 지원 id가 작은 쪽이 먼저 ACCEPTED가 된다")
  void sameAppliedAtLowerIdWins() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);
    long b = applied(jobId, bId, EARLY, d1);
    long c = applied(jobId, cId, EARLY, d1);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(statusOf(b)).isEqualTo("ACCEPTED");
    assertThat(statusOf(c)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-05] 같은 날짜 근무가 다른 공고에 있는 후보는 건너뛰어 APPLIED로 남고 다음 후보가 ACCEPTED다. 취소는 200이다")
  void scheduleConflictIsSkipped() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);
    long b = applied(jobId, bId, EARLY, d1);
    long c = applied(jobId, cId, LATE, d1);
    long otherJob = job(1, d1);
    acceptedOn(otherJob, bId, d1);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(statusOf(b)).isEqualTo("APPLIED");
    assertThat(statusOf(c)).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName("[APP-05] 후보가 고른 날짜 중 하나가 여전히 가득 차 있으면 건너뛰어 APPLIED로 남고 공고는 OPEN이다")
  void stillFullDateIsSkipped() throws Exception {
    long jobId = job(1, d1, d2);
    long a = acceptedOn(jobId, aId, d1);
    acceptedOn(jobId, cId, d2);
    long b = applied(jobId, bId, EARLY, d1, d2);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(statusOf(b)).isEqualTo("APPLIED");
    assertThat(jobStatus(jobId)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[APP-05] 자리가 있는 날짜만 고른 대기 지원은 다른 날짜의 취소로 수락되지 않는다")
  void applicationOnVacantDateIsNotAccepted() throws Exception {
    long jobId = job(1, d1, d2);
    long a = acceptedOn(jobId, aId, d1);
    long d = applied(jobId, bId, EARLY, d2);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(statusOf(d)).isEqualTo("APPLIED");
    assertThat(schedules(d)).isEmpty();
  }

  @Test
  @DisplayName("[APP-05] 가득 찬 날짜가 하나도 없으면 ACCEPTED 취소 뒤에도 대기 지원은 APPLIED 그대로다")
  void noFullDateNoBackfill() throws Exception {
    long jobId = job(3, d1);
    long a = acceptedOn(jobId, aId, d1);
    long b = applied(jobId, bId, EARLY, d1);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(statusOf(b)).isEqualTo("APPLIED");
    assertThat(jobStatus(jobId)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[APP-05] 오늘이 첫 작업일이면 ACCEPTED 취소는 200이고 승계가 없다")
  void noBackfillOnFirstWorkDate() throws Exception {
    long jobId = job(1, today, d1);
    long a = acceptedOn(jobId, aId, today, d1);
    long b = applied(jobId, bId, EARLY, today, d1);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(statusOf(a)).isEqualTo("CANCELED");
    assertThat(statusOf(b)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-05] (E-02) 후보가 없으면 ACCEPTED 취소로 CLOSED 공고가 OPEN이 된다")
  void withoutCandidateReopens() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(jobStatus(jobId)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[APP-05] 날짜 둘이 비면 각 날짜를 고른 대기 지원이 모두 ACCEPTED이고 공고는 CLOSED다")
  void backfillsTwoFreedDates() throws Exception {
    long jobId = job(1, d1, d2);
    long a = acceptedOn(jobId, aId, d1, d2);
    long b = applied(jobId, bId, EARLY, d1);
    long c = applied(jobId, cId, LATE, d2);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(statusOf(b)).isEqualTo("ACCEPTED");
    assertThat(statusOf(c)).isEqualTo("ACCEPTED");
    assertThat(jobStatus(jobId)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName(
      "[APP-05] 날짜 둘이 비었을 때 가득 찬 날짜를 고른 후보, 정지된 후보, 앞 후보가 채운 날짜를 고른 후보는 건너뛰고 지원 시각 순서로 ACCEPTED가 된다")
  void skipsUnfitWaitingInAppliedOrder() throws Exception {
    LocalDate d3 = today.plusDays(4);
    long jobId = job(1, d1, d2, d3);
    long a = acceptedOn(jobId, aId, d1, d2);
    acceptedOn(jobId, waiter("full@farm.com", "ACTIVE"), d3);
    long last = applied(jobId, cId, EARLY.plusHours(5), d2);
    long onFullDate = applied(jobId, waiter("w1@farm.com", "ACTIVE"), EARLY, d1, d3);
    long suspended = applied(jobId, waiter("w2@farm.com", "SUSPENDED"), EARLY.plusHours(1), d1, d2);
    long first = applied(jobId, bId, EARLY.plusHours(2), d1);
    long onTakenDate = applied(jobId, waiter("w3@farm.com", "ACTIVE"), EARLY.plusHours(3), d1, d2);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(List.of(statusOf(first), statusOf(last))).containsOnly("ACCEPTED");
    assertThat(List.of(statusOf(onFullDate), statusOf(suspended), statusOf(onTakenDate)))
        .containsOnly("APPLIED");
    assertThat(acceptedCounts(jobId)).containsExactly(1, 1, 1);
    assertThat(jobStatus(jobId)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName("[APP-05] 앞의 절반을 건너뛰는 대기자가 2명이든 40명이든 취소 한 번의 SELECT 수(잠금 조회 포함)가 같다")
  void selectCountDoesNotGrowWithWaiting() throws Exception {
    long few = selectsOfCancel("few", 2, d1);
    long many = selectsOfCancel("many", 40, d2);

    assertThat(many).isEqualTo(few);
  }

  @Test
  @DisplayName(
      "[APP-05] 같은 날 다른 근무가 있어 건너뛰는 대기자가 1명이든 20명이든 취소 한 번의 SELECT와 INSERT 수가 같고 그다음 대기자가 ACCEPTED가 된다")
  void statementCountDoesNotGrowWithScheduleConflicts() throws Exception {
    List<Long> few = statementsOfConflictedCancel("few", 1, d1);
    List<Long> many = statementsOfConflictedCancel("many", 20, d2);

    assertThat(many).isEqualTo(few);
  }

  private List<Long> statementsOfConflictedCancel(String prefix, int conflicted, LocalDate date)
      throws Exception {
    long jobId = job(1, date);
    long otherJob = job(conflicted, date);
    long a = acceptedOn(jobId, aId, date);
    MemberFixture.insertMany(jdbc, prefix, conflicted, "ACTIVE");
    jdbc.queryForList("SELECT id FROM member WHERE email LIKE ?", Long.class, prefix + "%")
        .forEach(id -> {
          acceptedOn(otherJob, id, date);
          applied(jobId, id, EARLY, date);
        });
    long expected = applied(jobId, waiter(prefix + "-next@farm.com", "ACTIVE"), LATE, date);
    long selects = statements("Com_select");
    long inserts = statements("Com_insert");

    cancel(a, workerA).andExpect(status().isOk());

    List<Long> counts =
        List.of(statements("Com_select") - selects, statements("Com_insert") - inserts);
    assertThat(statusOf(expected)).isEqualTo("ACCEPTED");
    return counts;
  }

  private long selectsOfCancel(String prefix, int waiting, LocalDate date) throws Exception {
    LocalDate fullDate = date.plusDays(10);
    long jobId = job(1, date, fullDate);
    long a = acceptedOn(jobId, aId, date);
    JobFixture.fill(jdbc, jobId);
    MemberFixture.insertMany(jdbc, prefix, waiting, "ACTIVE");
    List<Long> workers =
        jdbc.queryForList(
            "SELECT id FROM member WHERE email LIKE ? ORDER BY id", Long.class, prefix + "%");
    workers.subList(0, waiting / 2).forEach(id -> applied(jobId, id, EARLY, date, fullDate));
    long expected = applied(jobId, workers.get(waiting / 2), EARLY, date);
    workers.subList(waiting / 2 + 1, waiting).forEach(id -> applied(jobId, id, EARLY, date));
    long before = statements("Com_select");

    cancel(a, workerA).andExpect(status().isOk());

    long count = statements("Com_select") - before;
    assertThat(statusOf(expected)).isEqualTo("ACCEPTED");
    return count;
  }

  private long statements(String name) {
    return Long.parseLong(
        jdbc.queryForMap("SHOW SESSION STATUS LIKE '" + name + "'").get("Value").toString());
  }

  private long waiter(String email, String status) {
    return MemberFixture.insert(jdbc, encoder, email, "USER", status);
  }

  @Test
  @DisplayName("[APP-05] APPLIED 지원 취소는 승계하지 않는다")
  void appliedCancelDoesNotBackfill() throws Exception {
    long jobId = job(1, d1);
    acceptedOn(jobId, aId, d1);
    long b = applied(jobId, bId, EARLY, d1);
    long c = applied(jobId, cId, LATE, d1);

    cancel(c, login("c@farm.com")).andExpect(status().isOk());

    assertThat(statusOf(b)).isEqualTo("APPLIED");
    assertThat(backfillNotifications()).isZero();
  }

  @Test
  @DisplayName("[APP-05] 공고 취소(JOB-05)는 승계하지 않는다")
  void jobCancelDoesNotBackfill() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);
    long b = applied(jobId, bId, EARLY, d1);

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isOk());

    assertThat(statusOf(a)).isEqualTo("CANCELED");
    assertThat(statusOf(b)).isEqualTo("CANCELED");
    assertThat(backfillNotifications()).isZero();
  }

  @Test
  @DisplayName("[APP-05] 관리자의 공고 내리기는 승계하지 않는다")
  void hideDoesNotBackfill() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);
    long b = applied(jobId, bId, EARLY, d1);

    mockMvc
        .perform(
            withToken(post("/api/admin/jobs/{id}/hide", jobId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"사진이 부족합니다.\"}"))
        .andExpect(status().isOk());

    assertThat(statusOf(a)).isEqualTo("CANCELED");
    assertThat(statusOf(b)).isEqualTo("CANCELED");
    assertThat(backfillNotifications()).isZero();
  }

  @Test
  @DisplayName("[APP-05] 회원 정지로 인한 SYSTEM 취소는 승계하지 않는다")
  void suspendDoesNotBackfill() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);
    long b = applied(jobId, bId, EARLY, d1);
    long other = job(1, d2);
    long c = applied(other, cId, EARLY, d2);
    jdbc.update("UPDATE job_post SET poster_id = ? WHERE id = ?", aId, other);

    mockMvc
        .perform(
            withToken(post("/api/admin/members/" + aId + "/suspend"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}"))
        .andExpect(status().isOk());

    assertThat(statusOf(c)).isEqualTo("CANCELED");
    assertThat(canceledByOf(c)).isEqualTo("SYSTEM");
    assertThat(statusOf(a)).isEqualTo("ACCEPTED");
    assertThat(statusOf(b)).isEqualTo("APPLIED");
    assertThat(backfillNotifications()).isZero();
  }

  @Test
  @DisplayName("[APP-05] (E-17) 승계된 지원은 작업자와 구인자 조회에서 연락처가 공개되고 근무에 checkin_code가 있다")
  void backfilledApplicationDisclosesContacts() throws Exception {
    jdbc.update("UPDATE member SET phone = '010-1111-2222' WHERE id = ?", posterId);
    jdbc.update("UPDATE member SET phone = '010-3333-4444' WHERE id = ?", bId);
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);
    long b = applied(jobId, bId, EARLY, d1);

    cancel(a, workerA).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/applications/{id}", b).session(workerB))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.poster.phone").value("010-1111-2222"));
    mockMvc
        .perform(get("/api/applications/{id}", b).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicant.phone").value("010-3333-4444"));
    assertThat(schedules(b)).hasSize(1);
    assertThat((String) schedules(b).get(0).get("checkin_code")).matches("\\d{6}");
  }

  @Test
  @DisplayName(
      "[APP-05] (E-28) 승계된 지원은 근무 당일 checkin_code로 출근을 신고하고 구인자가 ATTENDED로 처리하면 일반 수락과 같이 COMPLETED와 UNPAID 정산이 생긴다")
  void backfilledApplicationChecksInAndSettles() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);
    long b = applied(jobId, bId, EARLY, d1);
    cancel(a, workerA).andExpect(status().isOk());
    String code = (String) schedules(b).get(0).get("checkin_code");
    doReturn(d1.atTime(3, 0).toInstant(ZoneOffset.UTC)).when(clock).instant();
    long scheduleId = WorkScheduleFixture.idOf(jdbc, b, d1);

    mockMvc
        .perform(
            withToken(post("/api/schedules/{id}/check-in", scheduleId))
                .session(workerB)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\"}".formatted(code)))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            withToken(patch("/api/schedules/{id}/attendance", scheduleId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attendance\":\"ATTENDED\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicationStatus").value("COMPLETED"))
        .andExpect(jsonPath("$.settlementId").isNumber());

    assertThat(
            jdbc.queryForMap(
                "SELECT attendance, checkin_type FROM work_schedule WHERE id = ?", scheduleId))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checkin_type", "CODE");
    assertThat(statusOf(b)).isEqualTo("COMPLETED");
    assertThat(
            jdbc.queryForMap(
                "SELECT status, work_days, amount = work_days * daily_wage AS exact FROM settlement"
                    + " WHERE application_id = ?",
                b))
        .containsEntry("status", "UNPAID")
        .containsEntry("work_days", 1)
        .containsEntry("exact", 1L);
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 승계 후보가 아예 없는 ACCEPTED 취소는 BACKFILL 알림이 없고 취소 알림만 생긴다")
  void noCandidateCreatesNoBackfillNotification() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(backfillNotifications()).isZero();
    assertThat(notifications(posterId)).hasSize(1);
  }

  @Test
  @DisplayName(
      "[NOT-02] (E-19) 승계 두 건이면 두 작업자에게 BACKFILL_ACCEPTED_TO_WORKER가, 구인자에게 BACKFILL_ACCEPTED_TO_POSTER 한 건과 취소 알림 한 건이 생긴다")
  void notifiesWorkersAndPoster() throws Exception {
    long jobId = job(1, d1, d2);
    long a = acceptedOn(jobId, aId, d1, d2);
    long b = applied(jobId, bId, EARLY, d1);
    long c = applied(jobId, cId, LATE, d2);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(notifications(bId))
        .singleElement()
        .satisfies(n -> {
          assertThat(n).containsEntry("type", "BACKFILL_ACCEPTED_TO_WORKER");
          assertThat(n).containsEntry("application_id", b);
        });
    assertThat(notifications(cId))
        .singleElement()
        .satisfies(n -> {
          assertThat(n).containsEntry("type", "BACKFILL_ACCEPTED_TO_WORKER");
          assertThat(n).containsEntry("application_id", c);
        });
    List<Map<String, Object>> posterRows = notifications(posterId);
    assertThat(posterRows.stream().map(n -> n.get("type")))
        .containsExactlyInAnyOrder("APPLICATION_CANCELED_BY_WORKER", "BACKFILL_ACCEPTED_TO_POSTER");
    Map<String, Object> summary =
        posterRows.stream()
            .filter(n -> "BACKFILL_ACCEPTED_TO_POSTER".equals(n.get("type")))
            .findFirst()
            .orElseThrow();
    assertThat(summary.get("application_id")).isNull();
    assertThat((String) summary.get("message")).contains("대기 지원 2건");
  }

  @Test
  @DisplayName(
      "[NOT-02] 구인자가 취소해 한 건 승계되면 구인자는 BACKFILL_ACCEPTED_TO_POSTER 한 건만, 취소된 작업자는 APPLICATION_CANCELED_BY_POSTER를 받는다")
  void posterCancelNotifications() throws Exception {
    long jobId = job(1, d1);
    long a = acceptedOn(jobId, aId, d1);
    applied(jobId, bId, EARLY, d1);

    cancel(a, poster).andExpect(status().isOk());

    assertThat(notifications(posterId))
        .singleElement()
        .satisfies(n -> assertThat(n).containsEntry("type", "BACKFILL_ACCEPTED_TO_POSTER"));
    assertThat(notifications(aId))
        .singleElement()
        .satisfies(n -> assertThat(n).containsEntry("type", "APPLICATION_CANCELED_BY_POSTER"));
  }

  @Test
  @DisplayName("[NOT-02] 승계가 없는 ACCEPTED 취소는 BACKFILL 알림을 만들지 않는다")
  void noBackfillNoNotification() throws Exception {
    long jobId = job(1, d1, d2);
    long a = acceptedOn(jobId, aId, d1);
    acceptedOn(jobId, cId, d2);
    applied(jobId, bId, EARLY, d1, d2);

    cancel(a, workerA).andExpect(status().isOk());

    assertThat(backfillNotifications()).isZero();
  }

  private long job(int headcount, LocalDate... dates) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(dates));
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, jobId);
    return jobId;
  }

  private long acceptedOn(long jobId, long workerId, LocalDate... dates) {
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
    jdbc.update(
        "UPDATE job_post SET status = 'CLOSED' WHERE id = ? AND NOT EXISTS (SELECT 1 FROM"
            + " job_post_date d WHERE d.job_post_id = job_post.id AND d.accepted_count <"
            + " job_post.headcount)",
        jobId);
    return id;
  }

  private long applied(long jobId, long workerId, LocalDateTime appliedAt, LocalDate... dates) {
    return ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", appliedAt, List.of(dates));
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private String canceledByOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT canceled_by FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private String jobStatus(long jobId) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId);
  }

  private List<Integer> acceptedCounts(long jobId) {
    return jdbc.queryForList(
        "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
        Integer.class,
        jobId);
  }

  private List<Map<String, Object>> schedules(long applicationId) {
    return jdbc.queryForList(
        "SELECT work_date, attendance, checkin_code FROM work_schedule WHERE application_id = ?"
            + " ORDER BY work_date",
        applicationId);
  }

  private List<Map<String, Object>> notifications(long memberId) {
    return jdbc.queryForList(
        "SELECT type, message, application_id FROM notification WHERE member_id = ? ORDER BY id",
        memberId);
  }

  private int backfillNotifications() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE type LIKE 'BACKFILL%'", Integer.class);
  }

  private ResultActions cancel(long applicationId, MockHttpSession session) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/applications/{id}/cancel", applicationId)).session(session));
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
}
