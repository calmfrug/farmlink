package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

class JobOfferAcceptConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final long GATE_SECONDS = 10;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void fixClock() {
    doReturn(NOW).when(clock).instant();
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_offer");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'oacc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[SEK-04][NOT-02] 같은 날짜에 다른 공고 근무가 수락된 구직자가 제안을 수락하면 409 SCHEDULE_CONFLICT이고 지원·근무·accepted_count가 변하지 않고 제안은 OFFERED다")
  void scheduleConflictChangesNothing() throws Exception {
    long posterId = member("oacc-poster@farm.com");
    long workerId = member("oacc-worker@farm.com");
    long existingJob = job(posterId, 3, TODAY.plusDays(5));
    long existing = ApplicationFixture.insert(jdbc, existingJob, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, existing, workerId, TODAY.plusDays(5));
    long jobId = job(posterId, 3, TODAY.plusDays(4), TODAY.plusDays(5));
    long offerId = offer(jobId, posterId, workerId);

    mockMvc
        .perform(accept(login("oacc-worker@farm.com"), offerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));

    assertThat(count("SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", jobId)).isZero();
    assertThat(count("SELECT COUNT(*) FROM work_schedule")).isEqualTo(1);
    assertThat(count("SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?", jobId))
        .isZero();
    assertThat(count("SELECT COUNT(*) FROM job_offer WHERE id = ? AND status = 'OFFERED'", offerId))
        .isEqualTo(1);
    assertThat(count("SELECT COUNT(*) FROM notification WHERE type = 'OFFER_ACCEPTED'")).isZero();
  }

  @RepeatedTest(5)
  @DisplayName(
      "[SEK-04] 같은 날짜에 자리가 1개인 공고에 그 날짜를 제안한 서로 다른 구직자의 제안 두 건을 동시에 수락하면 1건만 200이고 나머지는 409 HEADCOUNT_FULL이며 그 날짜의 수락 인원은 모집 인원이다")
  void twoOffersOneSlot() throws Exception {
    long posterId = member("oacc-poster@farm.com");
    long workerA = member("oacc-a@farm.com");
    long workerB = member("oacc-b@farm.com");
    long jobId = job(posterId, 1, TODAY.plusDays(5));
    long offerA = offer(jobId, posterId, workerA);
    long offerB = offer(jobId, posterId, workerB);

    List<String> results =
        race(
            call(accept(login("oacc-a@farm.com"), offerA)),
            call(accept(login("oacc-b@farm.com"), offerB)));

    assertThat(results).containsExactlyInAnyOrder("200", "409 HEADCOUNT_FULL");
    assertThat(count("SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?", jobId))
        .isEqualTo(1);
    assertThat(count("SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", jobId))
        .isEqualTo(1);
  }

  @RepeatedTest(5)
  @DisplayName("[SEK-04] 같은 공고에서 제안 수락과 지원 수락(남은 자리 1)을 동시에 보내면 1건만 성공하고 나머지는 HEADCOUNT_FULL이다")
  void offerAcceptVersusApplicationAccept() throws Exception {
    long posterId = member("oacc-poster@farm.com");
    long offered = member("oacc-a@farm.com");
    long applicant = member("oacc-b@farm.com");
    long jobId = job(posterId, 1, TODAY.plusDays(5));
    long offerId = offer(jobId, posterId, offered);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, applicant, "APPLIED");
    MockHttpSession workerSession = login("oacc-a@farm.com");
    MockHttpSession posterSession = login("oacc-poster@farm.com");

    List<String> results =
        race(
            call(accept(workerSession, offerId)),
            call(
                withToken(post("/api/applications/{id}/accept", applicationId))
                    .session(posterSession)));

    assertThat(results).containsExactlyInAnyOrder("200", "409 HEADCOUNT_FULL");
    assertThat(count("SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?", jobId))
        .isEqualTo(1);
    assertThat(count("SELECT COUNT(*) FROM job_application WHERE status = 'ACCEPTED'"))
        .isEqualTo(1);
  }

  @RepeatedTest(5)
  @DisplayName(
      "[SEK-04] 날짜가 겹치는 두 공고가 같은 구직자에게 보낸 제안 두 건을 동시에 수락하면 1건만 성공하고 나머지는 409 SCHEDULE_CONFLICT다")
  void overlappingOffersOneWorker() throws Exception {
    long posterA = member("oacc-pa@farm.com");
    long posterB = member("oacc-pb@farm.com");
    long workerId = member("oacc-worker@farm.com");
    long jobA = job(posterA, 3, TODAY.plusDays(4), TODAY.plusDays(5));
    long jobB = job(posterB, 3, TODAY.plusDays(5), TODAY.plusDays(6));
    long offerA = offer(jobA, posterA, workerId);
    long offerB = offer(jobB, posterB, workerId);
    MockHttpSession first = login("oacc-worker@farm.com");
    MockHttpSession second = login("oacc-worker@farm.com");

    List<String> results = race(call(accept(first, offerA)), call(accept(second, offerB)));

    assertThat(results).containsExactlyInAnyOrder("200", "409 SCHEDULE_CONFLICT");
    assertThat(count("SELECT SUM(accepted_count) FROM job_post_date")).isEqualTo(2);
    assertThat(count("SELECT COUNT(*) FROM job_application WHERE status = 'ACCEPTED'"))
        .isEqualTo(1);
  }

  @RepeatedTest(10)
  @DisplayName("[SEK-04] OFFERED 제안에 구직자의 수락과 구인자의 철회를 동시에 보내면 교착 없이 한쪽만 성공하고 제안 상태와 지원 유무가 맞는다")
  void acceptVersusCancel() throws Exception {
    long posterId = member("oacc-poster@farm.com");
    long workerId = member("oacc-worker@farm.com");
    long jobId = job(posterId, 3, TODAY.plusDays(5));
    long offerId = offer(jobId, posterId, workerId);
    MockHttpSession workerSession = login("oacc-worker@farm.com");
    MockHttpSession posterSession = login("oacc-poster@farm.com");

    List<String> results =
        race(
            call(accept(workerSession, offerId)),
            call(withToken(post("/api/offers/{id}/cancel", offerId)).session(posterSession)));

    assertThat(results).containsExactlyInAnyOrder("200", "409 INVALID_STATE");
    String state =
        jdbc.queryForObject("SELECT status FROM job_offer WHERE id = ?", String.class, offerId);
    int applications = count("SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", jobId);
    assertThat(state).isIn("ACCEPTED", "CANCELED");
    assertThat(applications).isEqualTo(state.equals("ACCEPTED") ? 1 : 0);
    assertThat(count("SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?", jobId))
        .isEqualTo(applications);
  }

  private List<String> race(Callable<String> first, Callable<String> second) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> a =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return first.call();
          });
      Future<String> b =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return second.call();
          });
      start.countDown();
      return List.of(a.get(), b.get());
    }
  }

  private Callable<String> call(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) {
    return () -> {
      var response = mockMvc.perform(request).andReturn().getResponse();
      int status = response.getStatus();
      if (status < 300) {
        return String.valueOf(status);
      }
      String body = response.getContentAsString();
      for (String code :
          List.of("HEADCOUNT_FULL", "SCHEDULE_CONFLICT", "INVALID_STATE", "DUPLICATE")) {
        if (body.contains("\"" + code + "\"")) {
          return status + " " + code;
        }
      }
      return status + " " + body;
    };
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder accept(
      MockHttpSession session, long offerId) {
    return withToken(post("/api/offers/{id}/accept", offerId)).session(session);
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, "USER", "ACTIVE");
  }

  private long job(long posterId, int headcount, LocalDate... dates) {
    long jobId = JobFixture.insert(jdbc, posterId, "OPEN", CREATED_AT, List.of(dates));
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, jobId);
    return jobId;
  }

  private long offer(long jobId, long posterId, long workerId) {
    List<Long> existing =
        jdbc.queryForList("SELECT id FROM seeker_post WHERE member_id = ?", Long.class, workerId);
    long postId =
        existing.isEmpty()
            ? SeekerPostFixture.insert(
                jdbc, workerId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(2)))
            : existing.get(0);
    return JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
  }

  private int count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Integer.class, args);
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
