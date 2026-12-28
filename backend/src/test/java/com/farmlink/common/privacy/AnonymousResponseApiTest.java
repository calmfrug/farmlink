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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
  @DisplayName("[PRV-02] 비로그인 공고 상세와 목록의 글에서 구인자 이름과 번지를 가리고 사진의 원래 이름을 뺀다")
  void jobTextIsMasked() throws Exception {
    jdbc.update(
        "UPDATE job_post SET title = '김농부네 사과 수확', work_detail = '사과로 12 수확',"
            + " description = '김농부입니다. 임동면 사과로 12로 오세요. 3명 구해요.' WHERE id = ?",
        jobId);
    JobFixture.insertFile(jdbc, jobId, "anon.jpg");

    mockMvc
        .perform(get("/api/jobs/{id}", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("김*부네 사과 수확"))
        .andExpect(jsonPath("$.workDetail").value("*** 수확"))
        .andExpect(jsonPath("$.description").value("김*부입니다. 임동면 ***로 오세요. 3명 구해요."))
        .andExpect(jsonPath("$.files[0].originalName").value("사진"));
    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].title").value("김*부네 사과 수확"))
        .andExpect(jsonPath("$.content[0].workDetail").value("*** 수확"));
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 문의 목록의 문의와 답변에서 질문자와 구인자의 이름과 번지를 가린다")
  void questionTextIsMasked() throws Exception {
    jdbc.update(
        "UPDATE job_question SET content = '박문의입니다. 김농부님, 사과로 12 맞나요?',"
            + " answer = '박문의님, 사과로 12 맞아요. 김농부 드림', answered_at = created_at"
            + " WHERE job_post_id = ?",
        jobId);

    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].content").value("박*의입니다. 김*부님, *** 맞나요?"))
        .andExpect(jsonPath("$.content[0].answer").value("박*의님, *** 맞아요. 김*부 드림"));
  }

  @Test
  @DisplayName("[PRV-02] 로그인한 회원은 공고의 글과 사진 이름을 그대로 받는다")
  void memberSeesOriginalText() throws Exception {
    jdbc.update("UPDATE job_post SET description = '김농부, 사과로 12' WHERE id = ?", jobId);
    JobFixture.insertFile(jdbc, jobId, "anon.jpg");
    String original =
        jdbc.queryForObject(
            "SELECT original_name FROM job_post_file WHERE job_post_id = ?", String.class, jobId);

    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(login("anon-asker@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.description").value("김농부, 사과로 12"))
        .andExpect(jsonPath("$.files[0].originalName").value(original));
  }

  @Test
  @DisplayName("[PRV-02] 로그인한 회원과 관리자는 공고 목록과 문의 목록의 글을 그대로 받는다")
  void memberAndAdminSeeOriginalListText() throws Exception {
    jdbc.update("UPDATE job_post SET title = '김농부네 사과로 12' WHERE id = ?", jobId);
    jdbc.update("UPDATE job_question SET content = '박문의, 사과로 12' WHERE job_post_id = ?", jobId);

    for (String email : List.of("anon-asker@farm.com", "anon-admin@farm.com")) {
      MockHttpSession session = login(email);
      mockMvc
          .perform(get("/api/jobs").session(session))
          .andExpect(jsonPath("$.content[0].title").value("김농부네 사과로 12"));
      mockMvc
          .perform(get("/api/jobs/{id}/questions", jobId).session(session))
          .andExpect(jsonPath("$.content[0].content").value("박문의, 사과로 12"));
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"사과로 12", "테헤란로 12길 5", "임동면 123번지", "마을회관 123-4번지", "사과로  12~14", "사과로 12번 집"})
  @DisplayName("[PRV-02] 설명에 번지만 있는 공고는 비로그인 검색어 결과에 없고 회원에게는 있다")
  void keywordCannotConfirmLotNumber(String place) throws Exception {
    jdbc.update("UPDATE job_post SET description = ? WHERE id = ?", place + " 앞이에요", jobId);

    expectKeywordTotals(place);
  }

  @ParameterizedTest
  @ValueSource(strings = {"title", "work_detail", "description"})
  @DisplayName("[PRV-02] 글에 구인자 이름만 있는 공고는 비로그인 검색어 결과에 없고 회원에게는 있다")
  void keywordCannotConfirmPosterName(String column) throws Exception {
    jdbc.update("UPDATE job_post SET " + column + " = '김농부네 사과밭' WHERE id = ?", jobId);

    expectKeywordTotals("사과밭");
  }

  @ParameterizedTest
  @CsvSource({
    "김농부, 김농부네, 김농보네",
    "100%농부, 100%농부네, 100년농부네",
    "kim_sj, KIM_SJ네, kimxsj네",
    "strasse, straße네, strase네",
    "cafe, cafe네, café네"
  })
  @DisplayName("[PRV-02] 이름이 한글이든 다른 글자든 글에 그 이름이 있는 공고만 비로그인 검색어 결과에서 빠진다")
  void keywordHidesOnlyJobsWithPosterName(String name, String hidden, String shown)
      throws Exception {
    long posterId =
        jdbc.queryForObject("SELECT poster_id FROM job_post WHERE id = ?", Long.class, jobId);
    jdbc.update("UPDATE member SET name = ? WHERE id = ?", name, posterId);
    long shownId = JobFixture.insert(jdbc, posterId, "OPEN");
    jdbc.update("UPDATE job_post SET description = ? WHERE id = ?", hidden + " 사과밭", jobId);
    jdbc.update("UPDATE job_post SET description = ? WHERE id = ?", shown + " 사과밭", shownId);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "사과밭"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(shownId));
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 검색어의 건수 쿼리도 번지가 있는 공고를 세지 않는다")
  void keywordCountSkipsHiddenJobs() throws Exception {
    long posterId =
        jdbc.queryForObject("SELECT poster_id FROM job_post WHERE id = ?", Long.class, jobId);
    JobFixture.insert(jdbc, posterId, "OPEN");
    JobFixture.insert(jdbc, posterId, "OPEN");
    jdbc.update("UPDATE job_post SET description = '사과로 12' WHERE id = ?", jobId);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "일손").param("size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @ParameterizedTest
  @ValueSource(strings = {"1", "1-", "로1", "로 1-1~", "가길 1"})
  @DisplayName("[PRV-02] 숫자를 2,000자까지 되풀이한 설명이 있어도 비로그인 검색어 검색은 200이다")
  void keywordSurvivesRepeatedNumbers(String unit) throws Exception {
    jdbc.update(
        "UPDATE job_post SET description = ? WHERE id = ?",
        unit.repeat(2000 / unit.length()),
        jobId);

    mockMvc.perform(get("/api/jobs").param("keyword", "일손")).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[PRV-02] 비로그인은 이름과 번지가 없는 공고를 인원과 기간이 적혀 있어도 검색어로 찾는다")
  void keywordFindsJobWithQuantities() throws Exception {
    jdbc.update(
        "UPDATE job_post SET description = ? WHERE id = ?", "앞으로 3명, 활동 5일. ".repeat(120), jobId);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "활동 5일"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1));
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
            "hourlyWage",
            "headcount",
            "remainingHeadcount",
            "status",
            "posterId",
            "posterName",
            "posterGradeCode",
            "posterAvgRating",
            "createdAt",
            "editable",
            "deletable",
            "address",
            "latitude",
            "longitude",
            "startTime",
            "endTime",
            "restMinutes",
            "workMinutes",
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
            "hourlyWage",
            "startTime",
            "endTime",
            "restMinutes",
            "workMinutes",
            "headcount",
            "remainingHeadcount",
            "status",
            "posterId",
            "posterName",
            "posterGradeCode",
            "posterAvgRating",
            "createdAt",
            "distanceKm",
            "remainingOnDate",
            "dateSlots",
            "pendingCount",
            "nextResponseDeadline",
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

  private void expectKeywordTotals(String keyword) throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("keyword", keyword))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
    mockMvc
        .perform(get("/api/jobs").param("keyword", keyword).session(login("anon-asker@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1));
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
