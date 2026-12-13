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

import com.farmlink.support.BlockFixture;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SeekerPostSearchApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);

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
  @DisplayName("[SEK-02] Clock 고정, 진행 중 글·지난 OPEN·CLOSED·HIDDEN·정지 회원의 글 중 진행 중 글만 최신순으로 온다")
  void searchReturnsOnlyInProgressNewestFirst() throws Exception {
    long older = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long newer = seed("ACTIVE", "OPEN", 5, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("ACTIVE", "OPEN", 6, "47", "HARVEST", 100000, TODAY.minusDays(1));
    seed("ACTIVE", "CLOSED", 7, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("ACTIVE", "HIDDEN", 8, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("SUSPENDED", "OPEN", 9, "47", "HARVEST", 100000, TODAY.plusDays(2));

    mockMvc
        .perform(get("/api/seeker-posts").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) newer, (int) older)))
        .andExpect(jsonPath("$.content[0].inProgress").value(true));
  }

  @Test
  @DisplayName("[SEK-02] workTypeCode=HARVEST로 검색하면 HARVEST 글과 작업 종류를 비운 글만 온다")
  void workTypeFilterIncludesBlank() throws Exception {
    long harvest = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long blank = seed("ACTIVE", "OPEN", 2, "47", null, 100000, TODAY.plusDays(2));
    seed("ACTIVE", "OPEN", 3, "47", "WEEDING", 100000, TODAY.plusDays(2));

    mockMvc
        .perform(get("/api/seeker-posts").param("workTypeCode", "HARVEST").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) blank, (int) harvest)));
  }

  @Test
  @DisplayName("[SEK-02] date 조건은 그 날짜가 seeker_post_date에 있는 글만 고른다")
  void dateFilterUsesAvailableDates() throws Exception {
    LocalDate target = TODAY.plusDays(3);
    seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(1), TODAY.plusDays(5));
    long match = seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, target);
    seed("ACTIVE", "OPEN", 3, "47", "HARVEST", 100000, TODAY.plusDays(2));

    mockMvc
        .perform(get("/api/seeker-posts").param("date", target.toString()).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) match)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"+10000-01-01", "0999-12-31", "-0001-01-01"})
  @DisplayName(
      "[SEK-02] date가 1000-01-01~9999-12-31 밖이면 400 INVALID_INPUT(field date)이고 문구는 날짜 범위 문구다")
  void dateOutOfRangeIsRejected(String date) throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts").param("date", date).session(viewer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("date"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("선택할 수 없는 날짜입니다. 날짜를 다시 고르세요."));
  }

  @ParameterizedTest
  @ValueSource(strings = {"1000-01-01", "9999-12-31"})
  @DisplayName("[SEK-02] date가 1000-01-01, 9999-12-31이면 범위 안이라 200이다")
  void dateBoundsAreAccepted(String date) throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts").param("date", date).session(viewer))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName(
      "[SEK-02] maxWage=120000이면 100,000원 글만 오고 maxWage=-1이면 400 INVALID_INPUT(field maxWage)이다")
  void maxWageFilterAndValidation() throws Exception {
    long cheap = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 130000, TODAY.plusDays(2));

    mockMvc
        .perform(get("/api/seeker-posts").param("maxWage", "120000").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) cheap)));
    mockMvc
        .perform(get("/api/seeker-posts").param("maxWage", "-1").session(viewer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("maxWage"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("희망 일당은 0 이상으로 입력해 주세요."));
  }

  @Test
  @DisplayName("[SEK-02] 조건을 함께 주면 모두 AND로 적용되고 totalElements가 목록 건수와 같다")
  void combinedFiltersAreAnded() throws Exception {
    LocalDate target = TODAY.plusDays(2);
    long match = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, target);
    seed("ACTIVE", "OPEN", 2, "41", "HARVEST", 100000, target);
    seed("ACTIVE", "OPEN", 3, "47", "WEEDING", 100000, target);
    seed("ACTIVE", "OPEN", 4, "47", "HARVEST", 130000, target);
    seed("ACTIVE", "OPEN", 5, "47", "HARVEST", 100000, TODAY.plusDays(4));

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("regionCode", "47")
                .param("workTypeCode", "HARVEST")
                .param("date", target.toString())
                .param("maxWage", "120000")
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value((int) match));
  }

  @Test
  @DisplayName("[SEK-02] 비로그인이 검색하면 401 UNAUTHORIZED다")
  void anonymousSearchIsUnauthorized() throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[SEK-02] 관리자 검색은 진행 중·작성자 ACTIVE 조건만 쓰고 차단은 걸러내지 않는다")
  void adminSearchIgnoresBlocks() throws Exception {
    long admin = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    long blocked = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long other = seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("ACTIVE", "CLOSED", 3, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("SUSPENDED", "OPEN", 4, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long blockedOwner = ownerOf(blocked);
    BlockFixture.active(jdbc, admin, blockedOwner, admin);

    mockMvc
        .perform(get("/api/seeker-posts").session(login("admin@farm.com")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[*].id").value(containsInAnyOrder((int) blocked, (int) other)));
  }

  private long ownerOf(long postId) {
    return jdbc.queryForObject(
        "SELECT member_id FROM seeker_post WHERE id = ?", Long.class, postId);
  }

  private long seed(
      String memberStatus,
      String postStatus,
      int createdDay,
      String regionCode,
      String workTypeCode,
      int wage,
      LocalDate... dates) {
    long ownerId =
        MemberFixture.insert(
            jdbc, passwordEncoder, "owner" + (++seq) + "@farm.com", "USER", memberStatus);
    return SeekerPostFixture.insert(
        jdbc,
        ownerId,
        postStatus,
        LocalDateTime.of(2031, 3, createdDay, 9, 0),
        List.of(dates),
        regionCode,
        workTypeCode,
        wage);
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
