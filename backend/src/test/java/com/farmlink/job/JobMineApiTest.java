package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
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
class JobMineApiTest extends SpyBeansIntegrationTestBase {

  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 1);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long otherId;
  private MockHttpSession poster;

  @BeforeEach
  void setUp() throws Exception {
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
  }

  @Test
  @DisplayName("[JOB-01] 본인 공고 HIDDEN·CANCELED·OPEN·CLOSED 각 1건과 다른 회원 공고가 있으면 본인 공고 4건만 최신순이다")
  void mineListsOwnJobsNewestFirst() throws Exception {
    long hidden = insertAt(posterId, "HIDDEN", 1);
    long canceled = insertAt(posterId, "CANCELED", 2);
    long open = insertAt(posterId, "OPEN", 3);
    long closed = insertAt(posterId, "CLOSED", 4);
    insertAt(otherId, "OPEN", 5);

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(4))
        .andExpect(jsonPath("$.content.length()").value(4))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(contains((int) closed, (int) open, (int) canceled, (int) hidden)))
        .andExpect(jsonPath("$.content[0].workDayCount").value(1))
        .andExpect(jsonPath("$.content[0].regionName").value("경북"));
  }

  @Test
  @DisplayName("[JOB-01] 본인 공고 여러 상태에서 status=OPEN으로 조회하면 OPEN만 온다")
  void mineFiltersByStatus() throws Exception {
    insertAt(posterId, "HIDDEN", 1);
    long open = insertAt(posterId, "OPEN", 2);
    insertAt(posterId, "CLOSED", 3);

    mockMvc
        .perform(get("/api/jobs/mine").param("status", "OPEN").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) open)))
        .andExpect(jsonPath("$.content[0].status").value("OPEN"));
  }

  @Test
  @DisplayName("[JOB-01] 첫 쪽이 가득 차면 내 공고 건수는 status와 작성자 조건을 적용한 수다")
  void mineCountAppliesStatusAndPoster() throws Exception {
    insertAt(posterId, "OPEN", 1);
    insertAt(posterId, "OPEN", 2);
    insertAt(posterId, "CLOSED", 3);
    insertAt(otherId, "OPEN", 4);

    mockMvc
        .perform(get("/api/jobs/mine").param("status", "OPEN").param("size", "1").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고는 내 공고 목록에 hiddenReason이 있고 editable은 false다")
  void mineShowsHiddenReason() throws Exception {
    long hidden = insertAt(posterId, "HIDDEN", 1);

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(hidden))
        .andExpect(jsonPath("$.content[0].status").value("HIDDEN"))
        .andExpect(jsonPath("$.content[0].hiddenReason").value("사진이 부족합니다."))
        .andExpect(jsonPath("$.content[0].editable").value(false));
  }

  @Test
  @DisplayName("[JOB-01] 비로그인이 내 공고를 조회하면 401 UNAUTHORIZED다")
  void mineRequiresLogin() throws Exception {
    mockMvc
        .perform(get("/api/jobs/mine"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[JOB-01] ADMIN이 내 공고를 조회하면 403 FORBIDDEN이다")
  void mineRejectsAdmin() throws Exception {
    mockMvc
        .perform(get("/api/jobs/mine").session(login("admin@farm.com")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[JOB-01] size 101로 내 공고를 조회하면 400 INVALID_INPUT이고 field size다")
  void mineRejectsOversizedPage() throws Exception {
    mockMvc
        .perform(get("/api/jobs/mine").param("size", "101").session(poster))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("size"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("페이지 크기는 1~100 사이로 입력하세요."));
  }

  private long insertAt(long owner, String status, int hour) {
    return JobFixture.insert(
        jdbc, owner, status, LocalDateTime.of(2031, 3, 1, hour, 0), List.of(WORK_DATE));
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
