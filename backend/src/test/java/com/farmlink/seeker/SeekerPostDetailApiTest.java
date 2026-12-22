package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.BlockFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.StatsFixture;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SeekerPostDetailApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionTemplate sqlSession;

  private long viewerId;
  private long ownerId;
  private long adminId;
  private MockHttpSession viewer;
  private MockHttpSession owner;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    viewerId = MemberFixture.insert(jdbc, passwordEncoder, "viewer@farm.com", "USER", "ACTIVE");
    ownerId = MemberFixture.insert(jdbc, passwordEncoder, "owner@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    viewer = login("viewer@farm.com");
    owner = login("owner@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[SEK-02] 활성 차단이 있는 회원의 글은 검색에 없고 상세는 404이며 차단을 풀면 다시 보인다")
  void blockHidesPostUntilReleased() throws Exception {
    long id = inProgressPost(ownerId);
    long blockId = BlockFixture.active(jdbc, viewerId, ownerId, adminId);

    mockMvc
        .perform(get("/api/seeker-posts").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0));
    mockMvc
        .perform(get("/api/seeker-posts/{id}", id).session(viewer))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    jdbc.update(
        "UPDATE member_block SET released_at = ?, released_by = ?, release_reason = '풀었습니다.'"
            + " WHERE id = ?",
        CREATED_AT.plusDays(1),
        adminId,
        blockId);
    sqlSession.clearCache();

    mockMvc
        .perform(get("/api/seeker-posts").session(viewer))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
    mockMvc
        .perform(get("/api/seeker-posts/{id}", id).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id));
  }

  @Test
  @DisplayName("[SEK-02] 조회자 id가 작성자 id보다 큰 활성 차단도 검색에서 빼고 상세는 404이다")
  void blockHidesPostWhenViewerIdIsHigher() throws Exception {
    long id = inProgressPost(viewerId);
    BlockFixture.active(jdbc, viewerId, ownerId, adminId);

    mockMvc
        .perform(get("/api/seeker-posts").session(owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0));
    mockMvc
        .perform(get("/api/seeker-posts/{id}", id).session(owner))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-02] 정지 회원의 진행 중 글은 다른 USER의 상세가 404 NOT_FOUND다")
  void suspendedAuthorPostIsNotFound() throws Exception {
    long suspendedOwner =
        MemberFixture.insert(jdbc, passwordEncoder, "susp2@farm.com", "USER", "SUSPENDED");
    long id = inProgressPost(suspendedOwner);

    mockMvc
        .perform(get("/api/seeker-posts/{id}", id).session(viewer))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-02] 검색과 상세의 seeker 등급·평점·완료·노쇼 수는 회원 프로필과 같다")
  void seekerStatsMatchProfile() throws Exception {
    StatsFixture.reviewOfWorker(jdbc, viewerId, ownerId, 4, CREATED_AT);
    StatsFixture.reviewOfWorker(jdbc, viewerId, ownerId, 5, CREATED_AT);
    long finished = StatsFixture.completedJob(jdbc, viewerId, CREATED_AT);
    StatsFixture.completedApplication(jdbc, finished, ownerId, CREATED_AT);
    StatsFixture.noShowOn(jdbc, viewerId, ownerId, TODAY.minusDays(3));
    long id = inProgressPost(ownerId);

    String profile = body(get("/api/members/{id}/profile", ownerId).session(viewer));
    String list = body(get("/api/seeker-posts").session(viewer));
    String detail = body(get("/api/seeker-posts/{id}", id).session(viewer));

    assertSameStats(list, "$.content[0].seeker.", profile);
    assertSameStats(detail, "$.seeker.", profile);
    assertThat(JsonPath.<Integer>read(detail, "$.seeker.completedCount")).isEqualTo(1);
    assertThat(JsonPath.<Integer>read(detail, "$.seeker.noShowCount90d")).isEqualTo(1);
    assertThat(JsonPath.<Double>read(detail, "$.seeker.avgRating")).isEqualTo(4.5);
  }

  @Test
  @DisplayName("[SEK-02] 비로그인이 상세를 조회하면 401 UNAUTHORIZED다")
  void anonymousDetailIsUnauthorized() throws Exception {
    long id = inProgressPost(ownerId);

    mockMvc
        .perform(get("/api/seeker-posts/{id}", id))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[SEK-02] 관리자는 차단·정지 조건이 있는 글과 HIDDEN 글의 상세를 200으로 보고 hiddenReason이 보인다")
  void adminSeesEveryPost() throws Exception {
    long blockedId = inProgressPost(ownerId);
    BlockFixture.active(jdbc, adminId, ownerId, adminId);
    long suspendedOwner =
        MemberFixture.insert(jdbc, passwordEncoder, "susp@farm.com", "USER", "SUSPENDED");
    long suspendedId = inProgressPost(suspendedOwner);
    long hiddenOwner =
        MemberFixture.insert(jdbc, passwordEncoder, "hidden@farm.com", "USER", "ACTIVE");
    long hiddenId = hiddenPost(hiddenOwner);

    mockMvc
        .perform(get("/api/seeker-posts/{id}", blockedId).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mine").value(false))
        .andExpect(jsonPath("$.offerable").value(false));
    mockMvc
        .perform(get("/api/seeker-posts/{id}", suspendedId).session(admin))
        .andExpect(status().isOk());
    mockMvc
        .perform(get("/api/seeker-posts/{id}", hiddenId).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"))
        .andExpect(jsonPath("$.hiddenReason").value("부적절한 소개 문구입니다."))
        .andExpect(jsonPath("$.hiddenAt").isNotEmpty());
  }

  @Test
  @DisplayName("[SEK-02] 작성자는 내 HIDDEN 글 상세를 200·mine true·hiddenReason과 함께 보고 다른 회원에게는 404다")
  void authorSeesOwnHiddenPost() throws Exception {
    long id = hiddenPost(ownerId);

    mockMvc
        .perform(get("/api/seeker-posts/{id}", id).session(owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mine").value(true))
        .andExpect(jsonPath("$.offerable").value(false))
        .andExpect(jsonPath("$.hiddenReason").value("부적절한 소개 문구입니다."));
    mockMvc
        .perform(get("/api/seeker-posts/{id}", id).session(viewer))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-02] Clock 고정, 날짜가 모두 지난 OPEN 글의 상세는 200이고 inProgress·offerable이 false다")
  void expiredOpenPostIsViewableButNotInProgress() throws Exception {
    long id =
        SeekerPostFixture.insert(jdbc, ownerId, "OPEN", CREATED_AT, List.of(TODAY.minusDays(1)));

    mockMvc
        .perform(get("/api/seeker-posts/{id}", id).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.inProgress").value(false))
        .andExpect(jsonPath("$.offerable").value(false))
        .andExpect(jsonPath("$.hiddenReason").value(nullValue()))
        .andExpect(jsonPath("$.mine").value(false));
  }

  private long inProgressPost(long memberId) {
    return SeekerPostFixture.insert(
        jdbc, memberId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(2), TODAY.plusDays(3)));
  }

  private long hiddenPost(long memberId) {
    long id =
        SeekerPostFixture.insert(jdbc, memberId, "HIDDEN", CREATED_AT, List.of(TODAY.plusDays(2)));
    jdbc.update(
        "UPDATE seeker_post SET hidden_reason = '부적절한 소개 문구입니다.', hidden_by = ?, hidden_at = ?"
            + " WHERE id = ?",
        adminId,
        CREATED_AT.plusDays(1),
        id);
    return id;
  }

  private static void assertSameStats(String json, String base, String profile) {
    assertThat(JsonPath.<String>read(json, base + "gradeCode"))
        .isEqualTo(JsonPath.<String>read(profile, "$.gradeCode"));
    assertThat(JsonPath.<Double>read(json, base + "avgRating"))
        .isEqualTo(JsonPath.<Double>read(profile, "$.avgRating"));
    assertThat(JsonPath.<Integer>read(json, base + "completedCount"))
        .isEqualTo(JsonPath.<Integer>read(profile, "$.completedCount"));
    assertThat(JsonPath.<Integer>read(json, base + "noShowCount90d"))
        .isEqualTo(JsonPath.<Integer>read(profile, "$.noShowCount90d"));
  }

  private String body(MockHttpServletRequestBuilder b) throws Exception {
    return mockMvc.perform(b).andReturn().getResponse().getContentAsString();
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
