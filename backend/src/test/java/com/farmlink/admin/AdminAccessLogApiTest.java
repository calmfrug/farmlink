package com.farmlink.admin;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@Transactional
class AdminAccessLogApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";
  private static final String REASON = "허위 정보로 가입한 사실이 확인됨";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @Autowired
  @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
  RequestMappingHandlerMapping handlerMapping;

  private long adminId;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[PRV-03] 관리자가 회원 상세를 조회하면 MEMBER_VIEW 한 행이 생기고 없는 회원 404는 남기지 않는다")
  void detailViewRecordsMemberViewAndNotFoundDoesNot() throws Exception {
    long userId =
        MemberFixture.insert(jdbc, passwordEncoder, "view-user@farm.com", "USER", "ACTIVE");

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + userId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("010-1234-5678"));

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT admin_id, action, target_member_id, summary, created_at"
                + " FROM admin_access_log");
    assertThat(rows).hasSize(1);
    Map<String, Object> row = rows.get(0);
    assertThat(((Number) row.get("admin_id")).longValue()).isEqualTo(adminId);
    assertThat(row.get("action")).isEqualTo("MEMBER_VIEW");
    assertThat(((Number) row.get("target_member_id")).longValue()).isEqualTo(userId);
    assertThat(row.get("summary")).isNull();
    assertThat(row.get("created_at")).isNotNull();

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/999999")).session(admin))
        .andExpect(status().isNotFound());

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isEqualTo(1);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"cross-site", "same-site", "none"})
  @DisplayName("[PRV-03] 같은 출처가 아니거나 Sec-Fetch-Site가 없는 회원 상세와 엑셀 요청은 403이고 기록하지 않는다")
  void otherOriginIsForbiddenAndNotRecorded(String site) throws Exception {
    long userId =
        MemberFixture.insert(jdbc, passwordEncoder, "view-user@farm.com", "USER", "ACTIVE");
    String range = "?from=2031-04-01&to=2031-04-02";

    for (String path :
        List.of(
            "/api/admin/members/" + userId,
            "/api/admin/members/0x" + Long.toHexString(userId),
            "/api/admin/members/excel",
            "/api/admin/settlements/excel" + range)) {
      for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.HEAD)) {
        MockHttpServletRequestBuilder request = request(method, path).session(admin);
        if (site != null) {
          request.header("Sec-Fetch-Site", site);
        }
        mockMvc.perform(request).andExpect(status().isForbidden());
      }
    }

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("[PRV-03] 같은 출처여도 일반회원의 회원 상세는 403, 비로그인은 401이고 기록하지 않는다")
  void sameOriginStillRequiresAdmin() throws Exception {
    long userId =
        MemberFixture.insert(jdbc, passwordEncoder, "view-user@farm.com", "USER", "ACTIVE");

    mockMvc
        .perform(
            sameOrigin(get("/api/admin/members/" + userId)).session(login("view-user@farm.com")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + userId)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("[PRV-03] 회원 상세 열람 기록의 summary와 모든 컬럼에 이름·이메일·전화번호 값이 없다")
  void detailViewRecordContainsNoPersonalDataValues() throws Exception {
    String email = "private-person@farm.com";
    String name = "김비밀";
    String phone = "010-7777-8888";
    long userId = MemberFixture.insert(jdbc, passwordEncoder, email, "USER", "ACTIVE");
    jdbc.update("UPDATE member SET name = ?, phone = ? WHERE id = ?", name, phone, userId);

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + userId)).session(admin))
        .andExpect(status().isOk());

    Map<String, Object> row =
        jdbc.queryForMap("SELECT * FROM admin_access_log WHERE target_member_id = ?", userId);
    assertThat(row.get("summary")).isNull();
    String allColumns = row.values().stream().map(String::valueOf).toList().toString();
    assertThat(allColumns).contains("MEMBER_VIEW");
    assertThat(allColumns).doesNotContain(email, name, phone);
  }

  @Test
  @DisplayName("[PRV-03] 회원 엑셀을 내려받으면 조건과 행 수 요약으로 MEMBER_EXCEL 한 행이 생긴다")
  void memberExcelRecordsSummary() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "kim@farm.com", "USER", "ACTIVE");

    mockMvc
        .perform(
            sameOrigin(get("/api/admin/members/excel"))
                .param("keyword", "kim")
                .param("status", "ACTIVE")
                .param("gradeCode", "SPROUT")
                .param("memberType", "USER")
                .param("resetRequested", "false")
                .session(admin))
        .andExpect(status().isOk());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT admin_id, action, target_member_id, summary, created_at"
                + " FROM admin_access_log WHERE action = 'MEMBER_EXCEL'");
    assertThat(((Number) row.get("admin_id")).longValue()).isEqualTo(adminId);
    assertThat(row.get("target_member_id")).isNull();
    assertThat(row.get("summary"))
        .isEqualTo("검색어 있음, 상태 ACTIVE, 등급 조건 있음, 회원 유형 USER, 재설정 요청 없음, 1행");
    assertThat(row.get("created_at")).isNotNull();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[PRV-03] 앞뒤 공백뿐인 검색어와 조건이 없으면 회원 엑셀 요약은 조건 없음과 행 수다")
  void blankKeywordIsNoCondition() throws Exception {
    mockMvc
        .perform(sameOrigin(get("/api/admin/members/excel")).param("keyword", "   ").session(admin))
        .andExpect(status().isOk());

    String summary =
        jdbc.queryForObject(
            "SELECT summary FROM admin_access_log WHERE action = 'MEMBER_EXCEL'", String.class);
    assertThat(summary).isEqualTo("조건 없음, 1행");
  }

  @Test
  @DisplayName("[PRV-03] 회원 엑셀 요약에는 검색어와 등급 코드 값이 들어가지 않는다")
  void memberExcelSummaryDoesNotContainKeywordOrGradeCode() throws Exception {
    String email = "secret-plus-specific@farm.com";
    String gradeCode = "x".repeat(300);
    MemberFixture.insert(jdbc, passwordEncoder, email, "USER", "ACTIVE");

    mockMvc
        .perform(
            sameOrigin(get("/api/admin/members/excel"))
                .param("keyword", email)
                .param("gradeCode", gradeCode)
                .session(admin))
        .andExpect(status().isOk());

    String summary =
        jdbc.queryForObject(
            "SELECT summary FROM admin_access_log WHERE action = 'MEMBER_EXCEL'", String.class);
    assertThat(summary).isEqualTo("검색어 있음, 등급 조건 있음, 0행");
    assertThat(summary).doesNotContain(email, gradeCode, "secret", gradeCode.substring(0, 10));
  }

  @Test
  @DisplayName("[PRV-03] 정산 엑셀을 내려받으면 기간과 행 수 요약으로 SETTLEMENT_EXCEL 한 행이 생긴다")
  void settlementExcelRecordsSummary() throws Exception {
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, "poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, passwordEncoder, "worker@farm.com", "USER", "ACTIVE");
    long jobId = JobFixture.insert(jdbc, posterId, "COMPLETED");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 2, "UNPAID");

    mockMvc
        .perform(
            sameOrigin(get("/api/admin/settlements/excel"))
                .param("from", "2031-04-01")
                .param("to", "2031-04-02")
                .session(admin))
        .andExpect(status().isOk());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT admin_id, target_member_id, summary, created_at"
                + " FROM admin_access_log WHERE action = 'SETTLEMENT_EXCEL'");
    assertThat(((Number) row.get("admin_id")).longValue()).isEqualTo(adminId);
    assertThat(row.get("target_member_id")).isNull();
    assertThat(row.get("summary")).isEqualTo("기간 2031-04-01~2031-04-02, 1행");
    assertThat(row.get("created_at")).isNotNull();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[PRV-03] 관리자가 회원 목록과 통계 엑셀을 호출해도 접근 기록이 생기지 않는다")
  void memberListAndStatsExcelDoNotRecord() throws Exception {
    mockMvc.perform(get("/api/admin/members").session(admin)).andExpect(status().isOk());
    mockMvc
        .perform(
            get("/api/admin/stats/excel")
                .param("from", "2031-04-01")
                .param("to", "2031-04-01")
                .session(admin))
        .andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("[PRV-03] 회원 작성·수정·정지·해제·등급 지정·탈퇴 처리 응답은 MEMBER_VIEW 행을 만들지 않는다")
  void writeResponsesDoNotRecordMemberView() throws Exception {
    mockMvc
        .perform(
            withToken(post("/api/admin/members"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"email\":\"created@farm.com\",\"password\":\"farm5678\",\"name\":\"박농부\","
                        + "\"phone\":\"010-1111-2222\",\"memberType\":\"USER\","
                        + "\"reason\":\"오프라인 신청서로 접수한 회원\"}"))
        .andExpect(status().isCreated());
    long userId =
        jdbc.queryForObject("SELECT id FROM member WHERE email = 'created@farm.com'", Long.class);

    mockMvc
        .perform(
            withToken(patch("/api/admin/members/" + userId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"새이름\",\"reason\":\"" + REASON + "\"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            withToken(post("/api/admin/members/" + userId + "/suspend"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            withToken(post("/api/admin/members/" + userId + "/resume"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"소명이 확인되어 해제함\"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            withToken(put("/api/admin/members/" + userId + "/grade"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"gradeCode\":\"GOOD\",\"reason\":\"우수 활동 회원으로 지정합니다.\","
                        + "\"lockedUntil\":\"2031-04-02\"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            withToken(post("/api/admin/members/" + userId + "/withdraw"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}"))
        .andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("[PRV-05] 접근 기록 목록은 최신순 3건이고 adminName이 있으며 action과 adminId 필터가 함께 적용된다")
  void listsNewestFirstWithAdminNameAndFilters() throws Exception {
    long userId = MemberFixture.insert(jdbc, passwordEncoder, "target@farm.com", "USER", "ACTIVE");
    long first =
        insertLog(adminId, "MEMBER_VIEW", userId, null, LocalDateTime.of(2031, 4, 1, 10, 0));
    long second =
        insertLog(adminId, "MEMBER_VIEW", userId, null, LocalDateTime.of(2031, 4, 1, 10, 1));
    long third =
        insertLog(adminId, "MEMBER_EXCEL", null, "조건 없음, 3행", LocalDateTime.of(2031, 4, 1, 10, 2));

    mockMvc
        .perform(get("/api/admin/access-logs").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id").value(contains((int) third, (int) second, (int) first)))
        .andExpect(jsonPath("$.content[0].adminId").value((int) adminId))
        .andExpect(jsonPath("$.content[0].adminName").value("김농부"))
        .andExpect(jsonPath("$.content[0].action").value("MEMBER_EXCEL"))
        .andExpect(jsonPath("$.content[0].targetMemberId").value(org.hamcrest.Matchers.nullValue()))
        .andExpect(jsonPath("$.content[0].summary").value("조건 없음, 3행"))
        .andExpect(jsonPath("$.content[0].createdAt").exists())
        .andExpect(jsonPath("$.content[1].action").value("MEMBER_VIEW"))
        .andExpect(jsonPath("$.content[1].targetMemberId").value((int) userId))
        .andExpect(jsonPath("$.content[1].summary").value(org.hamcrest.Matchers.nullValue()));

    mockMvc
        .perform(get("/api/admin/access-logs").param("action", "MEMBER_VIEW").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) second, (int) first)));

    mockMvc
        .perform(get("/api/admin/access-logs").param("adminId", "999999").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.content").value(empty()));

    mockMvc
        .perform(
            get("/api/admin/access-logs")
                .param("action", "MEMBER_VIEW")
                .param("adminId", String.valueOf(adminId))
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[PRV-05] 첫 쪽이 가득 차면 접근 기록 건수는 action과 adminId 조건을 함께 적용한 수다")
  void listCountAppliesActionAndAdminId() throws Exception {
    long otherAdmin =
        MemberFixture.insert(jdbc, passwordEncoder, "other-admin@farm.com", "ADMIN", "ACTIVE");
    LocalDateTime at = LocalDateTime.of(2031, 3, 31, 9, 0);
    insertLog(adminId, "MEMBER_VIEW", null, "첫 조회", at);
    insertLog(adminId, "MEMBER_VIEW", null, "둘째 조회", at.plusMinutes(1));
    insertLog(adminId, "MEMBER_EXCEL", null, "엑셀", at.plusMinutes(2));
    insertLog(otherAdmin, "MEMBER_VIEW", null, "다른 관리자", at.plusMinutes(3));

    mockMvc
        .perform(
            get("/api/admin/access-logs")
                .param("action", "MEMBER_VIEW")
                .param("adminId", String.valueOf(adminId))
                .param("size", "1")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[PRV-05] 허용 목록 밖의 action으로 접근 기록을 조회하면 400 INVALID_INPUT이고 field는 action이다")
  void unknownActionIsInvalidInput() throws Exception {
    mockMvc
        .perform(get("/api/admin/access-logs").param("action", "UNKNOWN").session(admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("action")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(TYPE_MISMATCH)));
  }

  @Test
  @DisplayName("[PRV-05] 일반회원이 접근 기록을 조회하면 403 FORBIDDEN이고 비로그인은 401이다")
  void userIsForbiddenAndAnonymousIsUnauthorized() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");
    MockHttpSession user = login("user@farm.com");

    mockMvc
        .perform(get("/api/admin/access-logs").session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(get("/api/admin/access-logs"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[PRV-05] 접근 기록 경로의 라우트는 GET 하나뿐이다")
  void accessLogsRouteHasOnlyGet() {
    List<RequestMethod> methods =
        handlerMapping.getHandlerMethods().entrySet().stream()
            .filter(e -> e.getKey().getPatternValues().contains("/api/admin/access-logs"))
            .flatMap(e -> e.getKey().getMethodsCondition().getMethods().stream())
            .toList();

    assertThat(methods).containsExactly(RequestMethod.GET);
  }

  private long insertLog(
      long adminId, String action, Long targetMemberId, String summary, LocalDateTime createdAt) {
    jdbc.update(
        "INSERT INTO admin_access_log (admin_id, action, target_member_id, summary, created_at)"
            + " VALUES (?, ?, ?, ?, ?)",
        adminId,
        action,
        targetMemberId,
        summary,
        createdAt);
    return jdbc.queryForObject(
        "SELECT MAX(id) FROM admin_access_log WHERE admin_id = ? AND action = ?",
        Long.class,
        adminId,
        action);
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
