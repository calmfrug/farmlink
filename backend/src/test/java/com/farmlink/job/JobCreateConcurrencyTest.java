package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

class JobCreateConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int REQUESTS = 2;
  private static final int TIMEOUT_SECONDS = 10;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'krace-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[JOB-01] 같은 Idempotency-Key의 등록 두 개가 둘 다 키 조회를 지난 뒤 INSERT해도 공고는 하나이고 둘 다 201로 같은 id를 받는다")
  void sameRequestKeyRaceCreatesOneJob() throws Exception {
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, "krace-poster@farm.com", "USER", "ACTIVE");
    MockHttpSession poster = login("krace-poster@farm.com");
    CountDownLatch bothLookedUp = new CountDownLatch(REQUESTS);
    doAnswer(
            invocation -> {
              Object found =
                  Mockito.mockingDetails(invocation.getMock())
                      .getMockCreationSettings()
                      .getDefaultAnswer()
                      .answer(invocation);
              bothLookedUp.countDown();
              assertThat(bothLookedUp.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                  .as("두 요청이 모두 키 조회를 지나야 INSERT끼리 경쟁한다")
                  .isTrue();
              return found;
            })
        .when(jobMapper)
        .findIdByRequestKey(any(), any());
    String body = body(LocalDate.now(clock).plusDays(3));

    List<String> results = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(REQUESTS)) {
      List<Future<String>> futures = new ArrayList<>();
      for (int i = 0; i < REQUESTS; i++) {
        futures.add(
            executor.submit(() -> {
              var response =
                  mockMvc
                      .perform(
                          withToken(post("/api/jobs"))
                              .session(poster)
                              .header("Idempotency-Key", "race-key")
                              .contentType(MediaType.APPLICATION_JSON)
                              .content(body))
                      .andReturn()
                      .getResponse();
              if (response.getStatus() != 201) {
                return String.valueOf(response.getStatus());
              }
              return "201:" + JsonPath.read(response.getContentAsString(), "$.id");
            }));
      }
      for (Future<String> future : futures) {
        results.add(future.get(TIMEOUT_SECONDS * 2L, TimeUnit.SECONDS));
      }
    }

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_post WHERE poster_id = ?", Integer.class, posterId))
        .isEqualTo(1);
    long jobId =
        jdbc.queryForObject(
            "SELECT id FROM job_post WHERE poster_id = ? AND request_key = 'race-key'",
            Long.class,
            posterId);
    assertThat(results).containsOnly("201:" + jobId);
  }

  private static String body(LocalDate workDate) {
    return """
    {"title":"사과 수확 일손 구합니다","regionCode":"47","cropCode":"FRUIT","workTypeCode":"HARVEST",
     "address":"경북 안동시 임동면 사과로 12","latitude":36.567890,"longitude":128.725678,
     "startTime":"08:00","endTime":"17:00","headcount":3,"dailyWage":120000,"workDates":["%s"]}
    """
        .formatted(workDate);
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
