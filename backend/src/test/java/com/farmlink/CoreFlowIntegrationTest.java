package com.farmlink;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class CoreFlowIntegrationTest extends SpyBeansIntegrationTestBase {

  private static final Instant POSTING_DAY = Instant.parse("2031-04-01T03:00:00Z");
  private static final Instant WORK_DAY = Instant.parse("2031-04-05T03:00:00Z");
  private static final String POSTER_EMAIL = "coreflow-poster@farm.com";
  private static final String WORKER_EMAIL = "coreflow-worker@farm.com";
  private static final String ADMIN_EMAIL = "coreflow-admin@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM review");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member_history");
    jdbc.update("DELETE FROM grade_history");
    jdbc.update("DELETE FROM member WHERE email LIKE 'coreflow-%@farm.com'");
  }

  @Test
  @DisplayName("빈 DB에서 가입, 공고, 승인, 지원, 수락, 출근, 정산, 지급 완료, 평가가 단계마다 기대 상태와 HTTP 코드로 이어진다")
  void coreFlow() throws Exception {
    doReturn(POSTING_DAY).when(clock).instant();
    MemberFixture.insert(jdbc, encoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");

    signup(POSTER_EMAIL, "구인자")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.memberType").value("USER"))
        .andExpect(jsonPath("$.status").value("ACTIVE"));
    signup(WORKER_EMAIL, "작업자").andExpect(status().isCreated());
    MockHttpSession poster = login(POSTER_EMAIL);
    MockHttpSession worker = login(WORKER_EMAIL);
    MockHttpSession admin = login(ADMIN_EMAIL);

    String created =
        send(
                post("/api/jobs"),
                poster,
                """
                {"title":"핵심 흐름 공고","regionCode":"47","cropCode":"APPLE","workTypeCode":"HARVEST",
                 "address":"경북 영주시 테스트로 1","startTime":"08:00","endTime":"17:00",
                 "headcount":1,"dailyWage":100000,"workDates":["2031-04-05"]}
                """)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    long jobId = JsonPath.parse(created).read("$.id", Long.class);

    send(get("/api/jobs/{id}", jobId), worker, null).andExpect(status().isNotFound());

    send(post("/api/admin/jobs/{id}/approve", jobId), admin, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"));
    send(get("/api/jobs/{id}", jobId), worker, null).andExpect(status().isOk());

    String applied =
        send(post("/api/jobs/{id}/applications", jobId), worker, null)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("APPLIED"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    long applicationId = JsonPath.parse(applied).read("$.id", Long.class);

    send(post("/api/applications/{id}/accept", applicationId), poster, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));
    assertThat(jobRow(jobId)).containsEntry("status", "CLOSED").containsEntry("accepted_count", 1);
    long scheduleId =
        jdbc.queryForObject(
            "SELECT id FROM work_schedule WHERE application_id = ?", Long.class, applicationId);

    doReturn(WORK_DAY).when(clock).instant();
    String attended =
        send(
                patch("/api/schedules/{id}/attendance", scheduleId),
                poster,
                "{\"attendance\":\"ATTENDED\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.applicationStatus").value("COMPLETED"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    long settlementId = JsonPath.parse(attended).read("$.settlementId", Long.class);

    send(get("/api/settlements?as=POSTER"), poster, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(settlementId))
        .andExpect(jsonPath("$.content[0].amount").value(100000))
        .andExpect(jsonPath("$.content[0].status").value("UNPAID"));

    send(post("/api/settlements/{id}/paid", settlementId), poster, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"));

    send(post("/api/applications/{id}/reviews", applicationId), poster, "{\"rating\":5}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.rating").value(5));
    send(post("/api/applications/{id}/reviews", applicationId), worker, "{\"rating\":4}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.rating").value(4));

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM review", Integer.class)).isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("COMPLETED");
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM settlement WHERE id = ?", String.class, settlementId))
        .isEqualTo("PAID");
  }

  private Map<String, Object> jobRow(long jobId) {
    return jdbc.queryForMap("SELECT status, accepted_count FROM job_post WHERE id = ?", jobId);
  }

  private ResultActions signup(String email, String name) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/signup"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"email":"%s","password":"%s","name":"%s","phone":"010-1234-5678",
                 "agreeTerms":true,"agreePrivacy":true}
                """
                    .formatted(email, PASSWORD, name)));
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

  private ResultActions send(
      MockHttpServletRequestBuilder builder, MockHttpSession session, String body)
      throws Exception {
    var request = withToken(builder).session(session);
    if (body != null) {
      request = request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    return mockMvc.perform(request);
  }
}
