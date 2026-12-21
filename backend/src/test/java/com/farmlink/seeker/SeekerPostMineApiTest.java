package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.contains;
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
class SeekerPostMineApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private MockHttpSession user;
  private long hiddenId;
  private long openId;
  private long closedId;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    long userId = MemberFixture.insert(jdbc, passwordEncoder, "seeker@farm.com", "USER", "ACTIVE");
    long otherId = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
    user = login("seeker@farm.com");
    List<LocalDate> dates = List.of(TODAY.plusDays(2));
    closedId =
        SeekerPostFixture.insert(jdbc, userId, "CLOSED", LocalDateTime.of(2031, 3, 1, 9, 0), dates);
    hiddenId =
        SeekerPostFixture.insert(jdbc, userId, "HIDDEN", LocalDateTime.of(2031, 3, 3, 9, 0), dates);
    openId =
        SeekerPostFixture.insert(jdbc, userId, "OPEN", LocalDateTime.of(2031, 3, 5, 9, 0), dates);
    SeekerPostFixture.insert(jdbc, otherId, "OPEN", LocalDateTime.of(2031, 3, 6, 9, 0), dates);
  }

  @Test
  @DisplayName("[SEK-01] 상태가 다른 내 구직 글 3건을 status 없이 조회하면 모든 상태가 최신순으로 온다")
  void listsAllStatusesNewestFirst() throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts/mine").session(user))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(contains((int) openId, (int) hiddenId, (int) closedId)))
        .andExpect(jsonPath("$.content[*].status").value(contains("OPEN", "HIDDEN", "CLOSED")))
        .andExpect(jsonPath("$.content[0].inProgress").value(true))
        .andExpect(jsonPath("$.content[0].availableDayCount").value(1));
  }

  @Test
  @DisplayName("[SEK-01] 첫 쪽이 가득 차면 내 구직 글 건수는 작성자와 status 조건을 함께 적용한 수다")
  void mineCountAppliesMemberAndStatus() throws Exception {
    long userId =
        jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, "seeker@farm.com");
    long otherId =
        jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, "other@farm.com");
    SeekerPostFixture.insert(
        jdbc, userId, "CLOSED", LocalDateTime.of(2031, 3, 7, 9, 0), List.of(TODAY.plusDays(2)));
    SeekerPostFixture.insert(
        jdbc, otherId, "CLOSED", LocalDateTime.of(2031, 3, 8, 9, 0), List.of(TODAY.plusDays(2)));

    mockMvc
        .perform(
            get("/api/seeker-posts/mine")
                .param("status", "CLOSED")
                .param("size", "1")
                .session(user))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[SEK-01] 내 구직 글을 status=CLOSED로 조회하면 CLOSED 글만 온다")
  void filtersByStatus() throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts/mine").param("status", "CLOSED").session(user))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) closedId)));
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
