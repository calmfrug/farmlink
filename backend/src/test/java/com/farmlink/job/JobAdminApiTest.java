package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobAdminApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String REASON = "사진이 부족합니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private LocalDate today;
  private MockHttpSession admin;
  private MockHttpSession user;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("admin@farm.com");
    user = login("poster@farm.com");
  }

  @ParameterizedTest
  @ValueSource(strings = {"approve", "reject"})
  @DisplayName("[JOB-04] 승인·반려 경로를 호출하면 404 NOT_FOUND다(경로가 없다)")
  void approveAndRejectPathsAreGone(String action) throws Exception {
    long id = job("OPEN", 1);

    act(action, id, admin, body(REASON))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(statusOf(id)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[JOB-04] USER로 로그인해 관리자 목록을 호출하면 403 FORBIDDEN이다")
  void userCannotListAdminJobs() throws Exception {
    mockMvc
        .perform(get("/api/admin/jobs").session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[JOB-04] OPEN·HIDDEN 공고와 작성자가 SUSPENDED인 공고를 status 없이 조회하면 모두 최신순으로 온다")
  void listsAllStatusesNewestFirst() throws Exception {
    long suspended = MemberFixture.insert(jdbc, encoder, "sus@farm.com", "USER", "SUSPENDED");
    long first = jobAt(posterId, "HIDDEN", 1);
    long second = jobAt(posterId, "OPEN", 2);
    long third = jobAt(suspended, "OPEN", 3);

    mockMvc
        .perform(get("/api/admin/jobs").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id").value(contains((int) third, (int) second, (int) first)));
  }

  @Test
  @DisplayName(
      "[JOB-03] 여러 상태의 공고에서 status=HIDDEN으로 조회하면 내린 공고만 오고 hiddenReason이 있으며 editable은 false다")
  void listFiltersHidden() throws Exception {
    long hidden = jobAt(posterId, "HIDDEN", 1);
    jobAt(posterId, "OPEN", 2);
    jobAt(posterId, "CANCELED", 3);

    mockMvc
        .perform(get("/api/admin/jobs").param("status", "HIDDEN").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) hidden)))
        .andExpect(jsonPath("$.content[0].hiddenReason").value("사진이 부족합니다."))
        .andExpect(jsonPath("$.content[0].editable").doesNotExist());
  }

  @Test
  @DisplayName("[JOB-04] 첫 쪽이 가득 차면 관리자 공고 건수는 status와 keyword 조건을 함께 적용한 수다")
  void adminListCountAppliesStatusAndKeyword() throws Exception {
    long first = jobAt(posterId, "OPEN", 1);
    long second = jobAt(posterId, "OPEN", 2);
    long hidden = jobAt(posterId, "HIDDEN", 3);
    long otherTitle = jobAt(posterId, "OPEN", 4);
    jdbc.update("UPDATE job_post SET title = '사과 수확 첫째' WHERE id = ?", first);
    jdbc.update("UPDATE job_post SET title = '사과 수확 둘째' WHERE id = ?", second);
    jdbc.update("UPDATE job_post SET title = '사과 수확 셋째' WHERE id = ?", hidden);
    jdbc.update("UPDATE job_post SET title = '사과 재배' WHERE id = ?", otherTitle);

    mockMvc
        .perform(
            get("/api/admin/jobs")
                .param("status", "OPEN")
                .param("keyword", "수확")
                .param("size", "1")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[JOB-04] 첫 쪽이 가득 차면 blinded=true 관리자 공고 건수는 가려졌고 HIDDEN이 아닌 공고 수다")
  void adminListCountAppliesBlindedCondition() throws Exception {
    long first = jobAt(posterId, "OPEN", 1);
    long second = jobAt(posterId, "CLOSED", 2);
    jobAt(posterId, "OPEN", 3);
    long hidden = jobAt(posterId, "HIDDEN", 4);
    jdbc.update(
        "UPDATE job_post SET blinded_at = '2031-03-31 10:00:00' WHERE id IN (?, ?, ?)",
        first,
        second,
        hidden);

    mockMvc
        .perform(get("/api/admin/jobs").param("blinded", "true").param("size", "1").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[JOB-04] 사유가 1자면 내리기는 400 INVALID_INPUT이고 field reason이다")
  void hideRejectsTooShortReason() throws Exception {
    long id = job("OPEN", 1);

    act("hide", id, admin, body("가"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("사유는 2~500자로 입력하세요."));

    assertThat(statusOf(id)).isEqualTo("OPEN");
  }

  @ParameterizedTest
  @ValueSource(strings = {"PENDING", "REJECTED"})
  @DisplayName("[JOB-03] 없어진 상태값으로 관리자 목록을 조회하면 400 INVALID_INPUT이다")
  void listRejectsRemovedStatus(String removed) throws Exception {
    mockMvc
        .perform(get("/api/admin/jobs").param("status", removed).session(admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("status"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("형식이 맞지 않습니다. 값을 확인하세요."));
  }

  @Test
  @DisplayName("[JOB-04] 제목이 다른 공고를 keyword로 조회하면 제목에 keyword가 든 공고만 온다")
  void listFiltersByKeyword() throws Exception {
    long apple = jobAt(posterId, "OPEN", 1);
    long pear = jobAt(posterId, "OPEN", 2);
    jdbc.update("UPDATE job_post SET title = '배 수확 100%' WHERE id = ?", pear);
    jdbc.update("UPDATE job_post SET title = '배 수확 1000' WHERE id = ?", apple);

    mockMvc
        .perform(get("/api/admin/jobs").param("keyword", "100%").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) pear)));
    mockMvc
        .perform(get("/api/admin/jobs").param("keyword", "수확").session(admin))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고를 관리자가 상세 조회하면 200이고 hiddenReason이 있다")
  void adminGetsHiddenDetail() throws Exception {
    long id = job("HIDDEN", 1);

    mockMvc
        .perform(get("/api/admin/jobs/{id}", id).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.status").value("HIDDEN"))
        .andExpect(jsonPath("$.hiddenReason").value("사진이 부족합니다."))
        .andExpect(jsonPath("$.workDates.length()").value(1));
  }

  private long job(String status, int daysFromToday) {
    return JobFixture.insert(
        jdbc,
        posterId,
        status,
        LocalDateTime.of(2031, 3, 1, 9, 0),
        List.of(today.plusDays(daysFromToday)));
  }

  private long jobAt(long poster, String status, int minute) {
    return JobFixture.insert(
        jdbc, poster, status, LocalDateTime.of(2031, 3, 1, 9, minute), List.of(today.plusDays(3)));
  }

  private String statusOf(long id) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, id);
  }

  private static String body(String reason) {
    return "{\"reason\":\"%s\"}".formatted(reason);
  }

  private ResultActions act(String action, long id, MockHttpSession session, String body)
      throws Exception {
    var request =
        withToken(post("/api/admin/jobs/{id}/" + action, id))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON);
    return mockMvc.perform(body == null ? request : request.content(body));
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
