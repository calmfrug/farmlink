package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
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
class JobKeywordSearchApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String KEYWORD_MESSAGE = "검색어는 50자 이하로 입력하세요.";
  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long plainPosterId;
  private long namedPosterId;
  private LocalDate workDate;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    workDate = LocalDate.now(clock).plusDays(5);
    plainPosterId = MemberFixture.insert(jdbc, encoder, "kw-plain@farm.com", "USER", "ACTIVE");
    namedPosterId = MemberFixture.insert(jdbc, encoder, "kw-named@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET name = ? WHERE id = ?", "샤인농장", namedPosterId);
  }

  @Test
  @DisplayName("[JOB-03] 제목·설명·작성자 이름에 각각 샤인이 든 OPEN 공고 3건과 없는 1건이면 keyword=샤인은 3건이다")
  void keywordMatchesTitleDescriptionAndPoster() throws Exception {
    Seed seed = seedShineJobs();

    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(
                    containsInAnyOrder((int) seed.title, (int) seed.content, (int) seed.poster)));
  }

  @Test
  @DisplayName("[JOB-03] 같은 데이터에서 searchType을 title·content·poster로 주면 그 범위의 1건만 온다")
  void searchTypeNarrowsScope() throws Exception {
    Seed seed = seedShineJobs();

    onlyHit("title", seed.title);
    onlyHit("content", seed.content);
    onlyHit("poster", seed.poster);
  }

  @Test
  @DisplayName("[JOB-03] 설명이 없는 공고는 searchType=content 검색에 나오지 않는다")
  void contentSearchSkipsNullDescription() throws Exception {
    long noDescription = job(plainPosterId, "사과 수확 일손");

    mockMvc
        .perform(get("/api/jobs").param("keyword", "사과").param("searchType", "content"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "사과").param("searchType", "title"))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) noDescription)));
  }

  @Test
  @DisplayName("[JOB-03] 세부 작업에만 검색어가 있는 공고는 all·content 검색에 나오고 title 검색에는 나오지 않으며 건수도 맞다")
  void workDetailIsSearchedByAllAndContent() throws Exception {
    long id = job(plainPosterId, "일손 구합니다 급해요");
    jdbc.update("UPDATE job_post SET work_detail = '드론 방제' WHERE id = ?", id);

    for (String searchType : new String[] {"all", "content"}) {
      mockMvc
          .perform(get("/api/jobs").param("keyword", "드론").param("searchType", searchType))
          .andExpect(jsonPath("$.totalElements").value(1))
          .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
    }
    mockMvc
        .perform(get("/api/jobs").param("keyword", "드론").param("searchType", "title"))
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.content").isEmpty());
  }

  @Test
  @DisplayName("[JOB-03] 품목이 FRUIT인 공고와 LIVESTOCK인 공고에서 cropCode=LIVESTOCK이면 축산 공고만 온다")
  void cropCodeFilterMatchesLivestock() throws Exception {
    long fruit = job(plainPosterId, "과수 일손 구합니다");
    long livestock = job(plainPosterId, "축산 일손 구합니다");
    jdbc.update("UPDATE job_post SET crop_code = 'LIVESTOCK' WHERE id = ?", livestock);

    mockMvc
        .perform(get("/api/jobs").param("cropCode", "LIVESTOCK"))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) livestock)));
  }

  @Test
  @DisplayName("[JOB-03] 검색어에 맞지만 지역이 다른 공고는 keyword와 regionCode를 함께 주면 나오지 않고 건수도 맞다")
  void keywordCombinesWithRegionCode() throws Exception {
    long gyeongbuk = job(plainPosterId, "샤인머스캣 수확");
    long seoul = job(plainPosterId, "샤인머스캣 선별");
    jdbc.update("UPDATE job_post SET region_code = '11' WHERE id = ?", seoul);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").param("regionCode", "47"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) gyeongbuk)));
  }

  @Test
  @DisplayName("[JOB-03] 제목에 100%가 든 공고와 100만 든 공고에서 keyword=100%는 앞의 것만 온다")
  void percentIsLiteral() throws Exception {
    long percent = job(plainPosterId, "일당 100% 지급");
    job(plainPosterId, "일당 100 지급");
    long underscore = job(plainPosterId, "A_B 농장");
    job(plainPosterId, "AxB 농장");

    mockMvc
        .perform(get("/api/jobs").param("keyword", "100%"))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) percent)));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "A_B"))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) underscore)));
  }

  @Test
  @DisplayName("[JOB-03] keyword가 공백뿐이면 조건 없이 전체 OPEN 목록이고 앞뒤 공백은 지우고 찾는다")
  void blankKeywordMeansNoCondition() throws Exception {
    seedShineJobs();

    mockMvc
        .perform(get("/api/jobs").param("keyword", "   "))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(4));
    mockMvc
        .perform(get("/api/jobs").param("keyword", " 샤인 "))
        .andExpect(jsonPath("$.totalElements").value(3));
  }

  @Test
  @DisplayName("[JOB-03] 공백을 지우고 51자인 keyword면 400 INVALID_INPUT이고 field keyword다")
  void keywordTooLong() throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("keyword", " " + "가".repeat(51) + " "))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("keyword"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(KEYWORD_MESSAGE));
    mockMvc
        .perform(get("/api/jobs").param("keyword", " " + "가".repeat(50) + " "))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("[JOB-03] searchType=writer면 400 INVALID_INPUT이고 field searchType이다")
  void searchTypeOutsideAllowList() throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").param("searchType", "writer"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("searchType"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(TYPE_MISMATCH));
  }

  @Test
  @DisplayName("[JOB-03] 정지된 구인자와 차단 관계 구인자의 공고가 검색어에 맞아도 결과에 없다")
  void suspendedAndBlockedPostersAreHidden() throws Exception {
    long visible = job(plainPosterId, "샤인머스캣 수확");
    long suspended = MemberFixture.insert(jdbc, encoder, "kw-susp@farm.com", "USER", "SUSPENDED");
    long blocked = MemberFixture.insert(jdbc, encoder, "kw-blocked@farm.com", "USER", "ACTIVE");
    long viewer = MemberFixture.insert(jdbc, encoder, "kw-viewer@farm.com", "USER", "ACTIVE");
    long admin = MemberFixture.insert(jdbc, encoder, "kw-admin@farm.com", "ADMIN", "ACTIVE");
    job(suspended, "샤인머스캣 선별");
    job(blocked, "샤인머스캣 포장");
    BlockFixture.active(jdbc, viewer, blocked, admin);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").session(login("kw-viewer@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) visible)));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인"))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  private void onlyHit(String searchType, long expectedId) throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").param("searchType", searchType))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) expectedId)));
  }

  private record Seed(long title, long content, long poster, long none) {}

  private Seed seedShineJobs() {
    long title = job(plainPosterId, "샤인머스캣 수확");
    long content = job(plainPosterId, "포도 수확 일손");
    jdbc.update("UPDATE job_post SET description = ? WHERE id = ?", "샤인 품종입니다.", content);
    long poster = job(namedPosterId, "포도 선별 일손");
    long none = job(plainPosterId, "사과 수확 일손");
    return new Seed(title, content, poster, none);
  }

  private long job(long posterId, String title) {
    long id =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    jdbc.update("UPDATE job_post SET title = ? WHERE id = ?", title, id);
    return id;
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
