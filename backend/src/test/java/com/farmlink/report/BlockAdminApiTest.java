package com.farmlink.report;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class BlockAdminApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final long MISSING_ID = 999_999L;
  private static final String COMMENT = "노쇼 이력과 신고 내용이 일치해 승인합니다.";
  private static final String REASON = "두 회원이 오해를 풀었다고 알려 왔습니다.";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String REASON_LENGTH = "사유는 2~500자로 입력하세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long cId;
  private long dId;
  private long adminId;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    aId = MemberFixture.insert(jdbc, encoder, "ba-a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "ba-b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "ba-c@farm.com", "USER", "ACTIVE");
    dId = MemberFixture.insert(jdbc, encoder, "ba-d@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "ba-admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("ba-admin@farm.com");
  }

  @Test
  @DisplayName("[RPT-07] 활성 차단 2건과 해제된 차단 1건이 있을 때 active=true로 조회하면 활성 2건만 최신순으로 온다")
  void activeTrueReturnsActiveNewestFirst() throws Exception {
    long older = BlockFixture.active(jdbc, aId, bId, adminId, at(2031, 3, 10));
    long newer = BlockFixture.active(jdbc, cId, dId, adminId, at(2031, 3, 20));
    BlockFixture.released(jdbc, aId, cId, adminId, at(2031, 3, 15));

    search(Map.of("active", "true"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[0].id").value(newer))
        .andExpect(jsonPath("$.content[0].active").value(true))
        .andExpect(jsonPath("$.content[1].id").value(older))
        .andExpect(jsonPath("$.content[1].active").value(true));
  }

  @Test
  @DisplayName("[RPT-07] 첫 쪽이 가득 차면 차단 건수는 memberId와 active 조건을 함께 적용한 수다")
  void listCountAppliesMemberAndActive() throws Exception {
    BlockFixture.active(jdbc, aId, bId, adminId, at(2031, 3, 10));
    BlockFixture.active(jdbc, aId, cId, adminId, at(2031, 3, 20));
    BlockFixture.active(jdbc, bId, dId, adminId, at(2031, 3, 15));
    BlockFixture.released(jdbc, aId, dId, adminId, at(2031, 3, 25));

    search(Map.of("memberId", String.valueOf(aId), "active", "true", "size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[RPT-07] 활성 차단 2건과 해제된 차단 1건이 있을 때 active=false로 조회하면 해제된 1건만 온다")
  void activeFalseReturnsReleasedOnly() throws Exception {
    BlockFixture.active(jdbc, aId, bId, adminId, at(2031, 3, 10));
    BlockFixture.active(jdbc, cId, dId, adminId, at(2031, 3, 20));
    long released = BlockFixture.released(jdbc, aId, cId, adminId, at(2031, 3, 15));

    search(Map.of("active", "false"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(released))
        .andExpect(jsonPath("$.content[0].active").value(false))
        .andExpect(jsonPath("$.content[0].releasedAt").value("2031-03-16T09:00:00+09:00"))
        .andExpect(jsonPath("$.content[0].releasedBy.id").value(adminId))
        .andExpect(jsonPath("$.content[0].releaseReason").value("오해가 풀렸습니다."));
  }

  @Test
  @DisplayName("[RPT-07] 회원 M이 low인 차단 1건과 high인 차단 1건이 있을 때 memberId=M으로 조회하면 2건이 모두 온다")
  void memberIdMatchesEitherSide() throws Exception {
    long mLow = BlockFixture.active(jdbc, bId, cId, adminId, at(2031, 3, 10));
    long mHigh = BlockFixture.active(jdbc, aId, bId, adminId, at(2031, 3, 11));
    BlockFixture.active(jdbc, cId, dId, adminId, at(2031, 3, 12));

    search(Map.of("memberId", String.valueOf(bId)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder((int) mLow, (int) mHigh)));
  }

  @Test
  @DisplayName(
      "[RPT-07] 신고 승인으로 생긴 차단을 목록 조회하면 memberA·memberB·reportId·reason·blockedBy·createdAt·active가 채워진다")
  void blockFromAcceptedReportIsFilled() throws Exception {
    long reportId = ReportFixture.insert(jdbc, aId, bId, at(2031, 3, 30));
    acceptReport(reportId);
    Long blockId = jdbc.queryForObject("SELECT id FROM member_block", Long.class);

    search(Map.of())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(blockId))
        .andExpect(jsonPath("$.content[0].memberA.id").value(aId))
        .andExpect(jsonPath("$.content[0].memberA.name").value("김농부"))
        .andExpect(jsonPath("$.content[0].memberB.id").value(bId))
        .andExpect(jsonPath("$.content[0].memberB.name").value("김농부"))
        .andExpect(jsonPath("$.content[0].reportId").value(reportId))
        .andExpect(jsonPath("$.content[0].reason").value(COMMENT))
        .andExpect(jsonPath("$.content[0].blockedBy.id").value(adminId))
        .andExpect(jsonPath("$.content[0].blockedBy.name").value("김농부"))
        .andExpect(jsonPath("$.content[0].createdAt").value("2031-04-01T12:00:00+09:00"))
        .andExpect(jsonPath("$.content[0].active").value(true));
  }

  @Test
  @DisplayName(
      "[RPT-07] 큰 id 회원이 작은 id 회원을 신고해 생긴 차단을 목록 조회하면 memberA.id가 작은 id, memberB.id가 큰 id다 (D68)")
  void memberAIsLowerId() throws Exception {
    long reportId = ReportFixture.insert(jdbc, dId, aId, at(2031, 3, 30));
    acceptReport(reportId);

    search(Map.of())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].memberA.id").value(aId))
        .andExpect(jsonPath("$.content[0].memberB.id").value(dId));
  }

  @Test
  @DisplayName(
      "[RPT-07] 활성 차단을 사유와 함께 해제하면 200 BlockItem(active false)이고 released_at·released_by·release_reason이 기록된다")
  void releaseRecordsRelease() throws Exception {
    long id = BlockFixture.active(jdbc, aId, bId, adminId);

    release(admin, id, reasonBody(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.memberA.id").value(aId))
        .andExpect(jsonPath("$.memberB.id").value(bId))
        .andExpect(jsonPath("$.active").value(false))
        .andExpect(jsonPath("$.releasedAt").value("2031-04-01T12:00:00+09:00"))
        .andExpect(jsonPath("$.releasedBy.id").value(adminId))
        .andExpect(jsonPath("$.releaseReason").value(REASON));

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT released_at, released_by, release_reason, active_key FROM member_block"
                + " WHERE id = ?",
            id);
    assertThat(row.get("released_at")).isEqualTo(NOW_KST);
    assertThat(row.get("released_by")).isEqualTo(adminId);
    assertThat(row.get("release_reason")).isEqualTo(REASON);
    assertThat(row.get("active_key")).isNull();
  }

  @Test
  @DisplayName("[RPT-07] A와 B 사이 차단을 해제하면 A의 GET /api/jobs에 B의 OPEN 공고가 다시 보인다")
  void releasedPairSeesJobsAgain() throws Exception {
    long bJob = job(bId);
    long id = BlockFixture.active(jdbc, aId, bId, adminId);
    MockHttpSession a = login("ba-a@farm.com");
    mockMvc
        .perform(get("/api/jobs").session(a))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));

    release(admin, id, reasonBody(REASON)).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/jobs").session(a))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(bJob));
  }

  @Test
  @DisplayName("[RPT-07] A와 B 사이 차단을 해제하면 A가 B의 OPEN 공고에 지원할 때 201 APPLIED다")
  void releasedPairCanApply() throws Exception {
    long bJob = job(bId);
    long id = BlockFixture.active(jdbc, aId, bId, adminId);

    release(admin, id, reasonBody(REASON)).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", bJob))
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, bJob))
                .session(login("ba-a@farm.com")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("APPLIED"));
  }

  @Test
  @DisplayName("[RPT-07] 해제된 차단을 다시 해제하면 409 INVALID_STATE이고 처음 해제 기록은 그대로다")
  void releasingReleasedIsInvalidState() throws Exception {
    long id = BlockFixture.released(jdbc, aId, bId, adminId);

    release(admin, id, reasonBody(REASON))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(
            jdbc.queryForObject(
                "SELECT release_reason FROM member_block WHERE id = ?", String.class, id))
        .isEqualTo("오해가 풀렸습니다.");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidReasons")
  @DisplayName("[RPT-07] 활성 차단을 reason 없이 또는 처리 사유 길이 밖으로 해제하면 400 INVALID_INPUT(field reason)이다")
  void invalidReasonIsInvalidInput(String body, String message) throws Exception {
    long id = BlockFixture.active(jdbc, aId, bId, adminId);

    release(admin, id, body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_block WHERE id = ? AND released_at IS NULL",
                Integer.class,
                id))
        .isEqualTo(1);
  }

  static Stream<Arguments> invalidReasons() {
    return Stream.of(
        Arguments.of("{}", REQUIRED),
        Arguments.of(reasonBody("   "), REQUIRED),
        Arguments.of(reasonBody("가"), REASON_LENGTH),
        Arguments.of(reasonBody("가".repeat(501)), REASON_LENGTH));
  }

  @Test
  @DisplayName("[RPT-07] 없는 차단 id를 해제하면 404 NOT_FOUND다")
  void missingBlockIsNotFound() throws Exception {
    release(admin, MISSING_ID, reasonBody(REASON))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[RPT-07] USER가 차단 목록 조회와 해제를 호출하면 둘 다 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    long id = BlockFixture.active(jdbc, aId, bId, adminId);
    MockHttpSession user = login("ba-c@farm.com");

    mockMvc
        .perform(get("/api/admin/blocks").session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    release(user, id, reasonBody(REASON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_block WHERE id = ? AND released_at IS NULL",
                Integer.class,
                id))
        .isEqualTo(1);
  }

  private void acceptReport(long reportId) throws Exception {
    mockMvc
        .perform(
            withToken(post("/api/admin/reports/{id}/accept", reportId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"" + COMMENT + "\"}"))
        .andExpect(status().isOk());
  }

  private ResultActions search(Map<String, String> params) throws Exception {
    var request = get("/api/admin/blocks").session(admin);
    params.forEach(request::param);
    return mockMvc.perform(request);
  }

  private ResultActions release(MockHttpSession session, long id, String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/blocks/{id}/release", id))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String reasonBody(String reason) {
    return "{\"reason\":\"" + reason + "\"}";
  }

  private long job(long posterId) {
    LocalDate workDate = LocalDate.now(clock).plusDays(5);
    return JobFixture.insert(
        jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
  }

  private static LocalDateTime at(int year, int month, int day) {
    return LocalDateTime.of(year, month, day, 9, 0);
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
