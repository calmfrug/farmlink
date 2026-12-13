package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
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
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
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

  @Test
  @DisplayName("[JOB-04] 첫 작업일이 내일인 PENDING 공고를 관리자가 승인하면 200이고 OPEN이다")
  void approvesTomorrow() throws Exception {
    long id = pending(today.plusDays(1));

    act("approve", id, admin, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.status").value("OPEN"));

    assertThat(statusOf(id)).isEqualTo("OPEN");
    assertThat(updatedAtOf(id)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[JOB-04] 첫 작업일이 오늘인 PENDING 공고를 승인하면 409 INVALID_STATE이고 PENDING 유지다")
  void approveOnFirstWorkDateIsRejected() throws Exception {
    long id = pending(today);

    act("approve", id, admin, null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(statusOf(id)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[JOB-04] 첫 작업일이 오늘인 PENDING 공고를 사유와 함께 반려하면 200이고 REJECTED, rejectReason이 저장된다")
  void rejectsOnFirstWorkDate() throws Exception {
    long id = pending(today);

    act("reject", id, admin, body(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.rejectReason").value(REASON));

    assertThat(statusOf(id)).isEqualTo("REJECTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT reject_reason FROM job_post WHERE id = ?", String.class, id))
        .isEqualTo(REASON);
    assertThat(updatedAtOf(id)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[JOB-04] 첫 작업일이 어제인 PENDING 공고를 사유와 함께 반려하면 200이고 REJECTED다")
  void rejectsPastPending() throws Exception {
    long id = pending(today.minusDays(1));

    act("reject", id, admin, body(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"));

    assertThat(statusOf(id)).isEqualTo("REJECTED");
  }

  @Test
  @DisplayName("[JOB-04] 첫 작업일이 어제인 PENDING 공고는 검색 결과에 없고 PENDING 그대로다")
  void pastPendingIsNotSearchable() throws Exception {
    long id = pending(today.minusDays(1));

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.content[*].id").value(not(hasItem((int) id))));

    assertThat(statusOf(id)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[JOB-04] 사유가 없으면 반려는 400 INVALID_INPUT이고 field reason이다")
  void rejectRequiresReason() throws Exception {
    long id = pending(today.plusDays(1));

    act("reject", id, admin, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("필수 항목이에요. 값을 입력하거나 골라 주세요."));

    assertThat(statusOf(id)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[JOB-04] 사유가 1자면 반려는 400 INVALID_INPUT이고 field reason이다")
  void rejectRejectsTooShortReason() throws Exception {
    long id = pending(today.plusDays(1));

    act("reject", id, admin, body("가"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("사유는 2~500자로 입력해 주세요."));

    assertThat(statusOf(id)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[JOB-04] 없는 공고 id를 승인하면 404 NOT_FOUND다")
  void approveUnknownJob() throws Exception {
    act("approve", 999_999L, admin, null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-04] USER로 로그인해 승인을 호출하면 403 FORBIDDEN이고 PENDING 유지다")
  void userCannotApprove() throws Exception {
    long id = pending(today.plusDays(1));

    act("approve", id, user, null)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(id)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[JOB-04] USER로 로그인해 반려를 호출하면 403 FORBIDDEN이고 PENDING 유지다")
  void userCannotReject() throws Exception {
    long id = pending(today.plusDays(1));

    act("reject", id, user, body(REASON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(id)).isEqualTo("PENDING");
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
  @DisplayName("[JOB-04] PENDING·OPEN 공고와 작성자가 SUSPENDED인 공고를 status 없이 조회하면 모두 최신순으로 온다")
  void listsAllStatusesNewestFirst() throws Exception {
    long suspended = MemberFixture.insert(jdbc, encoder, "sus@farm.com", "USER", "SUSPENDED");
    long first = jobAt(posterId, "PENDING", 1);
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
  @DisplayName("[JOB-04] status를 주면 그 상태의 공고만 온다")
  void listFiltersByStatus() throws Exception {
    long pending = jobAt(posterId, "PENDING", 1);
    jobAt(posterId, "OPEN", 2);

    mockMvc
        .perform(get("/api/admin/jobs").param("status", "PENDING").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) pending)));
  }

  @Test
  @DisplayName("[JOB-04] 제목이 다른 공고를 keyword로 조회하면 제목에 keyword가 든 공고만 온다")
  void listFiltersByKeyword() throws Exception {
    long apple = jobAt(posterId, "PENDING", 1);
    long pear = jobAt(posterId, "PENDING", 2);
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
  @DisplayName("[JOB-04] PENDING 공고를 관리자가 상세 조회하면 200 JobDetail이다")
  void adminGetsPendingDetail() throws Exception {
    long id = pending(today.plusDays(1));

    mockMvc
        .perform(get("/api/admin/jobs/{id}", id).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.status").value("PENDING"))
        .andExpect(jsonPath("$.workDates.length()").value(1));
  }

  private long pending(LocalDate firstWorkDate) {
    return JobFixture.insert(
        jdbc, posterId, "PENDING", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(firstWorkDate));
  }

  private long jobAt(long poster, String status, int minute) {
    return JobFixture.insert(
        jdbc, poster, status, LocalDateTime.of(2031, 3, 1, 9, minute), List.of(today.plusDays(3)));
  }

  private LocalDateTime updatedAtOf(long id) {
    return jdbc.queryForObject(
        "SELECT updated_at FROM job_post WHERE id = ?", LocalDateTime.class, id);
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
