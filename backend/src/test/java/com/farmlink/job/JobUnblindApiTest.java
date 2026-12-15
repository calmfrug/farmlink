package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
class JobUnblindApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final LocalDateTime CREATED = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDateTime BLINDED = LocalDateTime.of(2031, 3, 31, 10, 0, 0);
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 20);
  private static final String UNBLINDED_MESSAGE = "\"사과 수확 일손\" 공고가 다시 검색에 나옵니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private final List<Long> reporterIds = new ArrayList<>();
  private final List<MockHttpSession> reporters = new ArrayList<>();
  private MockHttpSession admin;
  private MockHttpSession user;
  private MockHttpSession stranger;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = member("poster", "USER");
    member("admin", "ADMIN");
    member("stranger", "USER");
    for (int i = 0; i < 4; i++) {
      reporterIds.add(member("reporter" + i, "USER"));
    }
    admin = login("admin");
    user = login("poster");
    stranger = login("stranger");
    for (int i = 0; i < 4; i++) {
      reporters.add(login("reporter" + i));
    }
  }

  @Test
  @DisplayName(
      "[RPT-09] 가려진 OPEN 공고를 관리자가 다시 보이게 하면 200이고 blindedAt이 null이며 blind_cleared_at이 처리 시각이고 구인자에게 JOB_UNBLINDED 알림이 1건 생긴다")
  void unblindClearsAndNotifies() throws Exception {
    long jobId = blindedJob("OPEN");

    unblind(jobId, admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(jobId))
        .andExpect(jsonPath("$.blindedAt").value(org.hamcrest.Matchers.nullValue()));

    assertThat(column(jobId, "blinded_at")).isNull();
    assertThat(column(jobId, "blind_cleared_at")).isEqualTo(NOW_KST);
    assertThat(
            jdbc.queryForList(
                "SELECT message FROM notification WHERE member_id = ? AND type = 'JOB_UNBLINDED'"
                    + " AND job_post_id = ?",
                String.class,
                posterId,
                jobId))
        .containsExactly(UNBLINDED_MESSAGE);
  }

  @Test
  @DisplayName("[RPT-09] 다시 보이게 한 공고는 GET /api/jobs 검색에 나오고 지원 이력이 없는 회원의 상세 조회가 200이다")
  void unblindedJobIsSearchableAndViewable() throws Exception {
    long jobId = blindedJob("OPEN");
    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(stranger))
        .andExpect(status().isNotFound());

    unblind(jobId, admin).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(jobId));
    mockMvc.perform(get("/api/jobs/{id}", jobId).session(stranger)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[RPT-09] 가려지지 않은 공고를 다시 보이게 하면 409 INVALID_STATE이고 없는 공고는 404 NOT_FOUND다")
  void notBlindedOrMissing() throws Exception {
    long jobId = job("OPEN");

    unblind(jobId, admin)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    unblind(jobId + 1000, admin)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    assertThat(count("notification")).isZero();
  }

  @Test
  @DisplayName("[RPT-09] 가려진 뒤 관리자가 내린 HIDDEN 공고를 다시 보이게 하면 409 INVALID_STATE이고 blinded_at이 그대로다")
  void hiddenAfterBlindIsNotUnblinded() throws Exception {
    long jobId = blindedJob("HIDDEN");

    unblind(jobId, admin)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(column(jobId, "blinded_at")).isEqualTo(BLINDED);
    assertThat(column(jobId, "blind_cleared_at")).isNull();
  }

  @Test
  @DisplayName("[RPT-09] 다시 보이게 한 공고와 그 공고의 RECEIVED 글 신고 3건이 있을 때 네 번째 신고자가 글 신고하면 201이고 가려지지 않는다")
  void unblindedJobIsNotBlindedAgain() throws Exception {
    long jobId = blindedJob("OPEN");
    for (int i = 0; i < 3; i++) {
      ReportFixture.insert(jdbc, reporterIds.get(i), posterId, "FAKE_POST", jobId, null, CREATED);
    }
    unblind(jobId, admin).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(post("/api/reports"))
                .session(reporters.get(3))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"targetId\":%d,\"reasonType\":\"FAKE_POST\",\"content\":\"부적절한 글이라 신고합니다.\",\"jobPostId\":%d}"
                        .formatted(posterId, jobId)))
        .andExpect(status().isCreated());

    assertThat(column(jobId, "blinded_at")).isNull();
  }

  @Test
  @DisplayName("[RPT-09] 가려진 공고의 RECEIVED 글 신고는 다시 보이기 뒤에도 RECEIVED 그대로이고 처리 필드가 비어 있다")
  void reportIsUntouched() throws Exception {
    long jobId = blindedJob("OPEN");
    long reportId =
        ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);

    unblind(jobId, admin).andExpect(status().isOk());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT status, admin_id, admin_comment, processed_at, block_id FROM report"
                + " WHERE id = ?",
            reportId);
    assertThat(row.get("status")).isEqualTo("RECEIVED");
    assertThat(row.get("admin_id")).isNull();
    assertThat(row.get("admin_comment")).isNull();
    assertThat(row.get("processed_at")).isNull();
    assertThat(row.get("block_id")).isNull();
  }

  @Test
  @DisplayName("[RPT-09] 일반회원이 다시 보이기를 보내면 403 FORBIDDEN이고 비로그인은 401 UNAUTHORIZED다")
  void onlyAdmin() throws Exception {
    long jobId = blindedJob("OPEN");

    unblind(jobId, user)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    unblind(jobId, null)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    assertThat(column(jobId, "blinded_at")).isEqualTo(BLINDED);
  }

  @Test
  @DisplayName(
      "[JOB-04] 가려진 공고 2건(가린 시각이 다름), 가려진 뒤 HIDDEN이 된 공고, 가려지지 않은 공고가 있을 때 blinded=true는 가려진 2건만 가린 시각 오름차순으로 주고 status=CLOSED를 더하면 CLOSED인 것만 준다")
  void blindedListFiltersAndSorts() throws Exception {
    long later = blindedJob("OPEN");
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", BLINDED.plusHours(1), later);
    long earlier = blindedJob("CLOSED");
    blindedJob("HIDDEN");
    job("OPEN");

    mockMvc
        .perform(get("/api/admin/jobs").param("blinded", "true").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[0].id").value(earlier))
        .andExpect(jsonPath("$.content[1].id").value(later));
    mockMvc
        .perform(
            get("/api/admin/jobs")
                .param("blinded", "true")
                .param("status", "CLOSED")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(earlier));
  }

  @Test
  @DisplayName("[JOB-04] blinded 없이 또는 blinded=false로 관리자 목록을 조회하면 모든 공고가 최신순이다")
  void withoutBlindedFilterListsAll() throws Exception {
    long first = blindedJob("OPEN");
    long second = blindedJob("HIDDEN");
    long third = job("OPEN");
    jdbc.update("UPDATE job_post SET created_at = ? WHERE id = ?", CREATED.plusDays(1), second);
    jdbc.update("UPDATE job_post SET created_at = ? WHERE id = ?", CREATED.plusDays(2), third);

    for (String blinded : List.of("", "false")) {
      var request = get("/api/admin/jobs").session(admin);
      if (!blinded.isEmpty()) {
        request = request.param("blinded", blinded);
      }
      mockMvc
          .perform(request)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalElements").value(3))
          .andExpect(jsonPath("$.content[0].id").value(third))
          .andExpect(jsonPath("$.content[1].id").value(second))
          .andExpect(jsonPath("$.content[2].id").value(first));
    }
  }

  @Test
  @DisplayName("[RPT-04] 가려진 공고를 가리키는 신고의 관리자 상세에는 postBlindedAt이 있고 다시 보이게 한 뒤에는 null이다")
  void reportDetailShowsPostBlindedAt() throws Exception {
    long jobId = blindedJob("OPEN");
    long reportId =
        ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);

    mockMvc
        .perform(get("/api/admin/reports/{id}", reportId).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.postBlindedAt").value("2031-03-31T10:00:00+09:00"));

    unblind(jobId, admin).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/admin/reports/{id}", reportId).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.postBlindedAt").value(org.hamcrest.Matchers.nullValue()));
  }

  private long member(String name, String type) {
    return MemberFixture.insert(jdbc, encoder, name + "@farm.com", type, "ACTIVE");
  }

  private long job(String status) {
    return JobFixture.insert(jdbc, posterId, status, CREATED, List.of(WORK_DATE));
  }

  private long blindedJob(String status) {
    long jobId = job(status);
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", BLINDED, jobId);
    return jobId;
  }

  private LocalDateTime column(long jobId, String column) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM job_post WHERE id = ?", LocalDateTime.class, jobId);
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }

  private ResultActions unblind(long jobId, MockHttpSession session) throws Exception {
    var request = withToken(post("/api/admin/jobs/{id}/unblind", jobId));
    return mockMvc.perform(session == null ? request : request.session(session));
  }

  private MockHttpSession login(String name) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"%s@farm.com\",\"password\":\"%s\"}"
                            .formatted(name, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
