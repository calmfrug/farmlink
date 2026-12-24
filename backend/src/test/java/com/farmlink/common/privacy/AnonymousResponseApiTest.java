package com.farmlink.common.privacy;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobQuestionFixture;
import com.farmlink.support.MemberFixture;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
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
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AnonymousResponseApiTest extends IntegrationTestBase {

  private static final String ADDRESS = "경북 안동시 임동면 사과로 12";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long jobId;

  @BeforeEach
  void setUp() {
    long posterId = MemberFixture.insert(jdbc, encoder, "anon-poster@farm.com", "USER", "ACTIVE");
    long askerId = MemberFixture.insert(jdbc, encoder, "anon-asker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "anon-admin@farm.com", "ADMIN", "ACTIVE");
    jdbc.update("UPDATE member SET name = '박문의' WHERE id = ?", askerId);
    jobId = JobFixture.insert(jdbc, posterId, "OPEN");
    jdbc.update(
        "UPDATE job_post SET address = ?, latitude = 36.567891, longitude = 128.987654"
            + " WHERE id = ?",
        ADDRESS,
        jobId);
    JobQuestionFixture.insert(
        jdbc, jobId, askerId, "주차할 곳이 있나요?", LocalDateTime.of(2031, 3, 1, 9, 0));
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 공고 상세는 구인자 이름을 가리고 주소는 시군구까지만, 좌표는 null로 준다")
  void detailIsMasked() throws Exception {
    mockMvc
        .perform(get("/api/jobs/{id}", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.posterName").value("김*부"))
        .andExpect(jsonPath("$.poster.name").value("김*부"))
        .andExpect(jsonPath("$.address").value("경북 안동시"))
        .andExpect(jsonPath("$.latitude").isEmpty())
        .andExpect(jsonPath("$.longitude").isEmpty());
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 공고 목록은 구인자 이름을 가린다")
  void searchIsMasked() throws Exception {
    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].posterName").value("김*부"));
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 거리순 공고 목록도 구인자 이름을 가린다")
  void distanceSearchIsMasked() throws Exception {
    mockMvc
        .perform(
            get("/api/jobs")
                .param("lat", "36.5")
                .param("lng", "128.9")
                .param("radiusKm", "50")
                .param("sort", "distanceAsc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].posterName").value("김*부"));
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 문의 목록은 질문자 이름을 가린다")
  void questionsAreMasked() throws Exception {
    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].asker.name").value("박*의"));
  }

  @Test
  @DisplayName("[PRV-02] 로그인한 회원은 공고 상세, 목록, 문의에서 이름과 주소, 좌표를 그대로 받는다")
  void memberSeesFullValues() throws Exception {
    expectFullValues(login("anon-asker@farm.com"));
  }

  @Test
  @DisplayName("[PRV-02] 관리자는 공고 상세, 목록, 문의에서 이름과 주소, 좌표를 그대로 받는다")
  void adminSeesFullValues() throws Exception {
    expectFullValues(login("anon-admin@farm.com"));
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 공고 상세의 필드는 정한 목록과 같다")
  void detailFieldsAreFixed() throws Exception {
    Map<String, Object> job = anonymousJson("/api/jobs/" + jobId, "$");

    assertThat(job)
        .containsOnlyKeys(
            "id",
            "title",
            "regionCode",
            "regionName",
            "cropCode",
            "cropName",
            "workTypeCode",
            "workTypeName",
            "workDetail",
            "firstWorkDate",
            "lastWorkDate",
            "workDayCount",
            "dailyWage",
            "headcount",
            "remainingHeadcount",
            "status",
            "posterId",
            "posterName",
            "posterGradeCode",
            "posterAvgRating",
            "thumbnailFileId",
            "createdAt",
            "editable",
            "deletable",
            "address",
            "latitude",
            "longitude",
            "startTime",
            "description",
            "workDates",
            "dateSlots",
            "files",
            "poster",
            "hiddenReason",
            "cancelReason",
            "myApplication",
            "hasActiveApplications",
            "blindedAt",
            "weather");
    assertThat(anonymousJson("/api/jobs/" + jobId, "$.poster"))
        .containsOnlyKeys("id", "name", "gradeCode", "avgRating", "completedCount");
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 공고 목록의 필드는 정한 목록과 같다")
  void searchFieldsAreFixed() throws Exception {
    assertThat(anonymousJson("/api/jobs", "$.content[0]"))
        .containsOnlyKeys(
            "id",
            "title",
            "regionCode",
            "regionName",
            "cropCode",
            "cropName",
            "workTypeCode",
            "workTypeName",
            "workDetail",
            "firstWorkDate",
            "lastWorkDate",
            "workDayCount",
            "dailyWage",
            "headcount",
            "remainingHeadcount",
            "status",
            "posterId",
            "posterName",
            "posterGradeCode",
            "posterAvgRating",
            "thumbnailFileId",
            "createdAt",
            "distanceKm",
            "editable",
            "deletable",
            "hiddenReason",
            "blindedAt");
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 문의 목록의 필드는 정한 목록과 같다")
  void questionFieldsAreFixed() throws Exception {
    String url = "/api/jobs/" + jobId + "/questions";

    assertThat(anonymousJson(url, "$.content[0]"))
        .containsOnlyKeys(
            "id",
            "jobPostId",
            "asker",
            "content",
            "answer",
            "answeredAt",
            "createdAt",
            "deletable");
    assertThat(anonymousJson(url, "$.content[0].asker")).containsOnlyKeys("id", "name");
  }

  private void expectFullValues(MockHttpSession session) throws Exception {
    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.posterName").value("김농부"))
        .andExpect(jsonPath("$.poster.name").value("김농부"))
        .andExpect(jsonPath("$.address").value(ADDRESS))
        .andExpect(jsonPath("$.latitude").value(36.567891))
        .andExpect(jsonPath("$.longitude").value(128.987654));
    mockMvc
        .perform(get("/api/jobs").session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].posterName").value("김농부"));
    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId).session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].asker.name").value("박문의"));
  }

  private Map<String, Object> anonymousJson(String url, String path) throws Exception {
    String body =
        mockMvc
            .perform(get(url))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    return JsonPath.read(body, path);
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
