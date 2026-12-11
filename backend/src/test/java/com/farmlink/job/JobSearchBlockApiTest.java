package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobSearchBlockApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long cId;
  private long adminId;
  private long aJob;
  private long bJob;
  private long cJob;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    aId = MemberFixture.insert(jdbc, encoder, "sb-a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "sb-b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "sb-c@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "sb-admin@farm.com", "ADMIN", "ACTIVE");
    LocalDate workDate = LocalDate.now(clock).plusDays(5);
    aJob = job(aId, workDate);
    bJob = job(bId, workDate);
    cJob = job(cId, workDate);
  }

  @Test
  @DisplayName("[RPT-06] A(low)와 B 사이 활성 차단이 있으면 A의 검색 결과와 totalElements에 B의 OPEN 공고가 없다")
  void lowSideDoesNotSeeBlockedJobs() throws Exception {
    BlockFixture.active(jdbc, aId, bId, adminId);

    search(login("sb-a@farm.com"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder((int) aJob, (int) cJob)));
  }

  @Test
  @DisplayName("[RPT-06] A(low)와 B 사이 활성 차단이 있으면 B(high)의 검색 결과와 totalElements에 A의 OPEN 공고가 없다")
  void highSideDoesNotSeeBlockedJobs() throws Exception {
    BlockFixture.active(jdbc, aId, bId, adminId);

    search(login("sb-b@farm.com"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder((int) bJob, (int) cJob)));
  }

  @Test
  @DisplayName("[RPT-06] A와 B 사이 활성 차단이 있어도 제3자 C와 비로그인의 검색에는 A와 B의 공고가 모두 보인다")
  void othersSeeBothJobs() throws Exception {
    BlockFixture.active(jdbc, aId, bId, adminId);

    search(login("sb-c@farm.com"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(containsInAnyOrder((int) aJob, (int) bJob, (int) cJob)));
    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(containsInAnyOrder((int) aJob, (int) bJob, (int) cJob)));
  }

  @Test
  @DisplayName("[RPT-06] A와 B 사이에 해제된 차단만 있으면 A의 검색에 B의 공고가 보인다")
  void releasedBlockDoesNotHideJobs() throws Exception {
    BlockFixture.released(jdbc, aId, bId, adminId);

    search(login("sb-a@farm.com"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(containsInAnyOrder((int) aJob, (int) bJob, (int) cJob)));
  }

  private long job(long posterId, LocalDate workDate) {
    return JobFixture.insert(
        jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
  }

  private ResultActions search(MockHttpSession session) throws Exception {
    return mockMvc.perform(get("/api/jobs").session(session));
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
