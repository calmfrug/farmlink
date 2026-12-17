package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class JobOfferConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final long GATE_SECONDS = 10;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM favorite_worker");
    jdbc.update("DELETE FROM job_offer");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'ocrace-%@farm.com'");
  }

  @RepeatedTest(5)
  @DisplayName(
      "[SEK-03] 같은 공고로 같은 구직자에게 제안 두 건을 동시에 보내면 하나만 201이고 하나는 409 DUPLICATE이며 OFFERED는 1건이다")
  void concurrentOffersToSameWorkerLeaveOneOffered() throws Exception {
    doReturn(NOW).when(clock).instant();
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, "ocrace-poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, passwordEncoder, "ocrace-worker@farm.com", "USER", "ACTIVE");
    long jobId = JobFixture.insert(jdbc, posterId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5)));
    long postId =
        SeekerPostFixture.insert(jdbc, workerId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(2)));
    MockHttpSession first = login("ocrace-poster@farm.com");
    MockHttpSession second = login("ocrace-poster@farm.com");
    CountDownLatch start = new CountDownLatch(1);

    List<String> results;
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> a =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return perform(offerRequest(first, postId, jobId));
          });
      Future<String> b =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return perform(offerRequest(second, postId, jobId));
          });
      start.countDown();
      results = List.of(a.get(), b.get());
    }

    assertThat(results).containsExactlyInAnyOrder("201", "409 DUPLICATE");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_offer WHERE job_post_id = ? AND status = 'OFFERED'",
                Integer.class,
                jobId))
        .isEqualTo(1);
  }

  @RepeatedTest(5)
  @DisplayName(
      "[SEK-07] 같은 공고·작업자에게 구직 글 경로와 다시 부르기 경로의 제안을 동시에 보내면 하나만 201이고 하나는 409 DUPLICATE이며 OFFERED는 1건이다")
  void concurrentSeekerPostAndFavoriteOffersLeaveOneOffered() throws Exception {
    doReturn(NOW).when(clock).instant();
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, "ocrace-poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, passwordEncoder, "ocrace-worker@farm.com", "USER", "ACTIVE");
    long jobId = JobFixture.insert(jdbc, posterId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5)));
    long postId =
        SeekerPostFixture.insert(jdbc, workerId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(2)));
    jdbc.update(
        "INSERT INTO favorite_worker (poster_id, worker_id, created_at) VALUES (?, ?, ?)",
        posterId,
        workerId,
        CREATED_AT);
    MockHttpSession first = login("ocrace-poster@farm.com");
    MockHttpSession second = login("ocrace-poster@farm.com");
    CountDownLatch start = new CountDownLatch(1);

    List<String> results;
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> a =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return perform(offerRequest(first, postId, jobId));
          });
      Future<String> b =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return perform(favoriteOfferRequest(second, workerId, jobId));
          });
      start.countDown();
      results = List.of(a.get(), b.get());
    }

    assertThat(results).containsExactlyInAnyOrder("201", "409 DUPLICATE");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_offer WHERE job_post_id = ? AND status = 'OFFERED'",
                Integer.class,
                jobId))
        .isEqualTo(1);
  }

  private String offerBody(long jobId) {
    List<String> dates =
        jdbc.queryForList(
            "SELECT work_date FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
            String.class,
            jobId);
    return "{\"jobPostId\":%d,\"workDates\":[%s]}"
        .formatted(jobId, String.join(",", dates.stream().map(d -> "\"" + d + "\"").toList()));
  }

  private MockHttpServletRequestBuilder offerRequest(
      MockHttpSession session, long postId, long jobId) {
    return withToken(post("/api/seeker-posts/{id}/offers", postId))
        .session(session)
        .contentType(MediaType.APPLICATION_JSON)
        .content(offerBody(jobId));
  }

  private MockHttpServletRequestBuilder favoriteOfferRequest(
      MockHttpSession session, long workerId, long jobId) {
    return withToken(post("/api/favorite-workers/{workerId}/offers", workerId))
        .session(session)
        .contentType(MediaType.APPLICATION_JSON)
        .content(offerBody(jobId));
  }

  private String perform(MockHttpServletRequestBuilder request) throws Exception {
    var response = mockMvc.perform(request).andReturn().getResponse();
    int status = response.getStatus();
    if (status < 300) {
      return String.valueOf(status);
    }
    String body = response.getContentAsString();
    for (String code : List.of("DUPLICATE", "INVALID_STATE")) {
      if (body.contains("\"" + code + "\"")) {
        return status + " " + code;
      }
    }
    return status + " " + body;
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
