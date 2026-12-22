package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SeekerPostKeywordSearchApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate DATE = LocalDate.of(2031, 3, 15);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private MockHttpSession viewer;
  private int seq;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    MemberFixture.insert(jdbc, passwordEncoder, "viewer@farm.com", "USER", "ACTIVE");
    viewer = login("viewer@farm.com");
  }

  @Test
  @DisplayName("[SEK-02] 제목·소개·작성자 이름에 각각 샤인이 든 글 3건과 없는 1건이면 keyword=샤인은 3건이다")
  void keywordMatchesTitleIntroAndSeeker() throws Exception {
    Seed seed = seedShinePosts();

    mockMvc
        .perform(get("/api/seeker-posts").param("keyword", "샤인").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(
                    containsInAnyOrder((int) seed.title, (int) seed.content, (int) seed.seeker)));
  }

  @Test
  @DisplayName("[SEK-02] 같은 데이터에서 searchType을 title·content·seeker로 주면 그 범위의 1건만 온다")
  void searchTypeNarrowsScope() throws Exception {
    Seed seed = seedShinePosts();

    onlyHit("title", seed.title);
    onlyHit("content", seed.content);
    onlyHit("seeker", seed.seeker);
  }

  @Test
  @DisplayName("[SEK-02] 소개가 없는 글은 searchType=content 검색에 나오지 않는다")
  void postWithoutIntroIsNotFoundByContent() throws Exception {
    long post = seedPost("사과 수확 가능", null, "일반");

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("keyword", "사과")
                .param("searchType", "content")
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0));
    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("keyword", "사과")
                .param("searchType", "title")
                .session(viewer))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) post)));
  }

  @Test
  @DisplayName("[SEK-02] 제목에 100%가 든 글과 100만 든 글에서 keyword=100%는 앞의 것만 온다")
  void percentIsLiteral() throws Exception {
    long percent = seedPost("수확 일당 100% 보장", null, "일반");
    seedPost("수확 일당 100 보장", null, "일반");

    mockMvc
        .perform(get("/api/seeker-posts").param("keyword", "100%").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) percent)));
  }

  @Test
  @DisplayName("[SEK-02] keyword가 공백뿐이면 조건 없이 전체 진행 중 목록이다")
  void blankKeywordIsNoCondition() throws Exception {
    seedShinePosts();

    mockMvc
        .perform(get("/api/seeker-posts").param("keyword", "   ").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(4));
  }

  @Test
  @DisplayName("[SEK-02] 공백을 지우고 51자인 keyword면 400 INVALID_INPUT이고 field keyword 하나다")
  void keywordTooLong() throws Exception {
    mockMvc
        .perform(
            get("/api/seeker-posts").param("keyword", " " + "가".repeat(51) + " ").session(viewer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("keyword"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("검색어는 50자 이하로 입력하세요."));
    mockMvc
        .perform(
            get("/api/seeker-posts").param("keyword", " " + "가".repeat(50) + " ").session(viewer))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("[SEK-02] searchType=poster면 400 INVALID_INPUT이고 field searchType이다")
  void searchTypeOutsideAllowList() throws Exception {
    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("keyword", "샤인")
                .param("searchType", "poster")
                .session(viewer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("searchType"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("형식이 맞지 않습니다. 값을 확인하세요."));
  }

  private void onlyHit(String searchType, long expectedId) throws Exception {
    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("keyword", "샤인")
                .param("searchType", searchType)
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) expectedId)));
  }

  private record Seed(long title, long content, long seeker, long none) {}

  private Seed seedShinePosts() {
    long title = seedPost("샤인머스캣 수확 가능", "경력 있어요.", "일반");
    long content = seedPost("포도 수확 가능", "샤인 품종 경험이 있어요.", "일반");
    long seeker = seedPost("포도 선별 가능", "경력 있어요.", "샤인농부");
    long none = seedPost("사과 수확 가능", "경력 있어요.", "일반");
    return new Seed(title, content, seeker, none);
  }

  private long seedPost(String title, String intro, String memberName) {
    long ownerId =
        MemberFixture.insert(
            jdbc, passwordEncoder, "owner" + (++seq) + "@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET name = ? WHERE id = ?", memberName, ownerId);
    long id =
        SeekerPostFixture.insert(
            jdbc, ownerId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(DATE));
    jdbc.update("UPDATE seeker_post SET title = ?, intro = ? WHERE id = ?", title, intro, id);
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
