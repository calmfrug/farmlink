package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class AdminMemberUpdateApiTest extends IntegrationTestBase {

  private static final String REASON = "본인 요청으로 정보를 정정함";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String REASON_MESSAGE = "사유는 2~500자로 입력하세요.";
  private static final String NAME_MESSAGE = "이름은 2~20자로 입력하세요.";
  private static final String PHONE_MESSAGE = "연락처 형식이 맞지 않습니다. 010-0000-0000처럼 입력하세요.";
  private static final String REGION_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PhoneCipher phoneCipher;

  private final JsonMapper json = JsonMapper.builder().build();
  private MockHttpSession admin;
  private long adminId;
  private long userId;

  @BeforeEach
  void setUp() throws Exception {
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET region_code = '46' WHERE id = ?", userId);
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[MEM-06] name, phone, regionCode와 reason으로 USER를 수정하면 상세 조회에 바뀐 값이 나온다")
  void updatesUser() throws Exception {
    patch(
            userId,
            "{\"name\":\"새이름\",\"phone\":\"010-9999-8888\",\"regionCode\":\"11\",\"reason\":\""
                + REASON
                + "\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("새*름"));

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + userId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("새이름"))
        .andExpect(jsonPath("$.phone").value("010-9999-8888"))
        .andExpect(jsonPath("$.regionCode").value("11"));
  }

  @Test
  @DisplayName("[MEM-06] ADMIN 회원도 수정할 수 있다")
  void updatesAdminMember() throws Exception {
    long otherAdmin =
        MemberFixture.insert(jdbc, passwordEncoder, "admin2@farm.com", "ADMIN", "ACTIVE");

    patch(
            otherAdmin,
            "{\"name\":\"관리자둘\",\"phone\":\"010-7777-6666\",\"regionCode\":\"11\",\"reason\":\""
                + REASON
                + "\"}")
        .andExpect(status().isOk());

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + otherAdmin)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.memberType").value("ADMIN"))
        .andExpect(jsonPath("$.name").value("관리자둘"))
        .andExpect(jsonPath("$.phone").value("010-7777-6666"))
        .andExpect(jsonPath("$.regionCode").value("11"));
  }

  @Test
  @DisplayName("[MEM-06] name만 보내면 name만 바뀌고 phone과 regionCode는 그대로다")
  void keepsAbsentFields() throws Exception {
    patch(userId, "{\"name\":\"새이름\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("새*름"))
        .andExpect(jsonPath("$.phone").value("***-****-5678"))
        .andExpect(jsonPath("$.regionCode").value("46"));
  }

  @Test
  @DisplayName("[MEM-08] name을 바꾸면 member_history에 처리 관리자, UPDATE, before·after, reason이 남는다")
  void recordsHistoryRow() throws Exception {
    patch(userId, "{\"name\":\"새이름\",\"reason\":\"" + REASON + "\"}").andExpect(status().isOk());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT admin_id, action, reason, changes FROM member_history WHERE member_id = ?",
            userId);
    assertThat(((Number) row.get("admin_id")).longValue()).isEqualTo(adminId);
    assertThat(row.get("action")).isEqualTo("UPDATE");
    assertThat(row.get("reason")).isEqualTo(REASON);
    JsonNode changes = json.readTree(row.get("changes").toString());
    assertThat(changes.get("name").get("before").asString()).isEqualTo("김농부");
    assertThat(changes.get("name").get("after").asString()).isEqualTo("새이름");
  }

  @Test
  @DisplayName("[MEM-08] name만 바꾸면 changes에 phone과 regionCode 항목이 없다")
  void changesHaveOnlyChangedFields() throws Exception {
    patch(userId, "{\"name\":\"새이름\",\"reason\":\"" + REASON + "\"}").andExpect(status().isOk());

    JsonNode changes = changes();
    assertThat(changes.size()).isEqualTo(1);
    assertThat(changes.has("name")).isTrue();
    assertThat(changes.has("phone")).isFalse();
    assertThat(changes.has("regionCode")).isFalse();
  }

  @Test
  @DisplayName("[MEM-08] changes에 password 키나 비밀번호 해시가 없다")
  void changesHaveNoPassword() throws Exception {
    patch(userId, "{\"name\":\"새이름\",\"phone\":\"010-0000-1111\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isOk());

    String stored =
        jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, userId);
    String raw = jdbc.queryForObject("SELECT changes FROM member_history", String.class);
    assertThat(raw).contains("\"name\"").contains("새이름");
    assertThat(changes().has("password")).isFalse();
    assertThat(raw).doesNotContain(stored).doesNotContain("password");
  }

  @Test
  @DisplayName("[MEM-06] phone과 regionCode를 null로 보내면 지워지고 changes에 before와 null after가 남는다")
  void nullClearsPhoneAndRegion() throws Exception {
    patch(userId, "{\"phone\":null,\"regionCode\":null,\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value(nullValue()))
        .andExpect(jsonPath("$.regionCode").value(nullValue()));

    JsonNode changes = changes();
    String storedBefore = changes.get("phone").get("before").asString();
    assertThat(storedBefore).startsWith("v1:").doesNotContain("010-1234-5678");
    assertThat(phoneCipher.decrypt(storedBefore)).isEqualTo("010-1234-5678");
    assertThat(changes.get("phone").get("after").isNull()).isTrue();
    assertThat(changes.get("regionCode").get("before").asString()).isEqualTo("46");
    assertThat(changes.get("regionCode").get("after").isNull()).isTrue();
  }

  @Test
  @DisplayName("[MEM-06] name을 null로 보내면 400 INVALID_INPUT이고 field name이다")
  void nullNameIsRejected() throws Exception {
    patch(userId, "{\"name\":null,\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("name")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
  }

  @Test
  @DisplayName("[MEM-08] reason만 보내면 200이고 값은 그대로이며 member_history 행이 생기지 않는다")
  void reasonOnlyChangesNothing() throws Exception {
    patch(userId, "{\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("김*부"))
        .andExpect(jsonPath("$.phone").value("***-****-5678"))
        .andExpect(jsonPath("$.regionCode").value("46"));

    assertThat(historyCount()).isZero();
  }

  @Test
  @DisplayName("[MEM-08] 지금과 같은 name으로 보내면 200이고 member_history 행이 생기지 않는다")
  void sameValueWritesNothing() throws Exception {
    LocalDateTime before =
        jdbc.queryForObject(
            "SELECT updated_at FROM member WHERE id = ?", LocalDateTime.class, userId);

    patch(userId, "{\"name\":\"김농부\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("김*부"));

    assertThat(historyCount()).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT updated_at FROM member WHERE id = ?", LocalDateTime.class, userId))
        .isEqualTo(before);
  }

  @Test
  @DisplayName(
      "[MEM-08] reason이 없으면 400 INVALID_INPUT이고 field reason이며 member와 member_history가 그대로다")
  void reasonRequired() throws Exception {
    patch(userId, "{\"name\":\"새이름\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));

    assertThat(jdbc.queryForObject("SELECT name FROM member WHERE id = ?", String.class, userId))
        .isEqualTo("김농부");
    assertThat(historyCount()).isZero();
  }

  @Test
  @DisplayName("[MEM-08] 공백만 있는 reason은 필수 문구의 400이다")
  void blankReasonIsRequired() throws Exception {
    patch(userId, "{\"name\":\"새이름\",\"reason\":\"   \"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
  }

  @Test
  @DisplayName("[MEM-08] 길이 밖 reason이면 400 INVALID_INPUT이고 field reason이다")
  void reasonLengthOutOfRange() throws Exception {
    for (String reason : List.of("가", "가".repeat(501))) {
      patch(userId, "{\"name\":\"새이름\",\"reason\":\"" + reason + "\"}")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
          .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REASON_MESSAGE)));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"관리자", "탈퇴회원"})
  @DisplayName(
      "[MEM-06] 관리자가 회원 이름을 관리자나 탈퇴회원으로 바꾸면 400 INVALID_INPUT(name, 금지 이름 문구)이고 이름과 이력이 그대로다")
  void reservedName(String name) throws Exception {
    String before =
        jdbc.queryForObject("SELECT name FROM member WHERE id = ?", String.class, userId);

    patch(userId, "{\"name\":\"" + name + "\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("name")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("이 이름은 쓸 수 없습니다. 다른 이름을 입력하세요.")));

    assertThat(jdbc.queryForObject("SELECT name FROM member WHERE id = ?", String.class, userId))
        .isEqualTo(before);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_history WHERE member_id = ?", Integer.class, userId))
        .isZero();
  }

  @Test
  @DisplayName("[MEM-06] 형식을 어긴 name과 phone이면 400 INVALID_INPUT이고 두 field가 모두 나온다")
  void invalidNameAndPhone() throws Exception {
    patch(userId, "{\"name\":\"가\",\"phone\":\"01012345678\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(2)))
        .andExpect(
            jsonPath("$.fieldErrors[?(@.field=='name')].message").value(contains(NAME_MESSAGE)))
        .andExpect(
            jsonPath("$.fieldErrors[?(@.field=='phone')].message").value(contains(PHONE_MESSAGE)));
  }

  @Test
  @DisplayName("[MEM-06] 없는 regionCode면 400 INVALID_INPUT이고 field regionCode다")
  void unknownRegionCode() throws Exception {
    patch(userId, "{\"regionCode\":\"ZZ\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("regionCode")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REGION_MESSAGE)));
  }

  @Test
  @DisplayName("[MEM-06] use_yn이 N인 regionCode면 400 INVALID_INPUT이고 field regionCode다")
  void inactiveRegionCode() throws Exception {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '11'");

    patch(userId, "{\"regionCode\":\"11\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("regionCode")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REGION_MESSAGE)));
  }

  @Test
  @DisplayName("[MEM-06] 탈퇴 회원을 수정하면 409 INVALID_STATE이고 이력이 생기지 않는다")
  void withdrawnMemberConflicts() throws Exception {
    long withdrawn =
        MemberFixture.insert(jdbc, passwordEncoder, "gone@farm.com", "USER", "WITHDRAWN");

    patch(withdrawn, "{\"name\":\"새이름\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    patch(withdrawn, "{\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(historyCount(withdrawn)).isZero();
  }

  @Test
  @DisplayName("[MEM-06] 없는 회원 id를 수정하면 404 NOT_FOUND다")
  void unknownMemberIsNotFound() throws Exception {
    patch(999_999L, "{\"name\":\"새이름\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[MEM-08] 수정 이력 3건을 조회하면 최신순이고 각 항목에 필드가 모두 있다")
  void historyIsNewestFirst() throws Exception {
    insertHistory(userId, "첫번째 사유", LocalDateTime.of(2026, 12, 1, 10, 0));
    insertHistory(userId, "세번째 사유", LocalDateTime.of(2026, 12, 3, 10, 0));
    insertHistory(userId, "두번째 사유", LocalDateTime.of(2026, 12, 2, 10, 0));

    ResultActions result =
        mockMvc
            .perform(get("/api/admin/members/" + userId + "/history").session(admin))
            .andExpect(status().isOk())
            .andExpect(
                jsonPath("$.content[*].reason").value(contains("세번째 사유", "두번째 사유", "첫번째 사유")))
            .andExpect(jsonPath("$.content", hasSize(3)));
    for (int i = 0; i < 3; i++) {
      String item = "$.content[" + i + "]";
      result
          .andExpect(jsonPath(item + ".adminId").value((int) adminId))
          .andExpect(jsonPath(item + ".adminName").value("김농부"))
          .andExpect(jsonPath(item + ".action").value("UPDATE"))
          .andExpect(jsonPath(item + ".changes.name.before").value("김*전"))
          .andExpect(jsonPath(item + ".changes.name.after").value("박*후"))
          .andExpect(jsonPath(item + ".createdAt").exists());
    }
  }

  @Test
  @DisplayName("[MEM-08] 첫 쪽이 가득 차면 수정 이력 건수는 회원 조건을 적용한 수다")
  void historyCountAppliesMember() throws Exception {
    long otherId = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
    insertHistory(userId, "첫번째 사유", LocalDateTime.of(2026, 12, 1, 10, 0));
    insertHistory(userId, "두번째 사유", LocalDateTime.of(2026, 12, 2, 10, 0));
    insertHistory(otherId, "다른 회원 사유", LocalDateTime.of(2026, 12, 3, 10, 0));

    mockMvc
        .perform(get("/api/admin/members/" + userId + "/history").param("size", "1").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[MEM-08] 이력 25건에 size 10으로 page 2를 조회하면 content는 5건이다")
  void historyPaging() throws Exception {
    for (int i = 0; i < 25; i++) {
      insertHistory(userId, "사유 " + i + "번째", LocalDateTime.of(2026, 12, 1, 10, 0).plusMinutes(i));
    }

    mockMvc
        .perform(
            get("/api/admin/members/" + userId + "/history")
                .param("page", "2")
                .param("size", "10")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(5)))
        .andExpect(jsonPath("$.totalElements").value(25))
        .andExpect(jsonPath("$.totalPages").value(3));
  }

  @Test
  @DisplayName("[MEM-08] 없는 회원 id의 이력을 조회하면 404 NOT_FOUND다")
  void historyOfUnknownMember() throws Exception {
    mockMvc
        .perform(get("/api/admin/members/999999/history").session(admin))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[MEM-06] 로그인한 USER가 수정하거나 이력을 조회하면 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    MockHttpSession user = login("user@farm.com");

    mockMvc
        .perform(
            withToken(
                    org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                        "/api/admin/members/" + userId))
                .session(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"새이름\",\"reason\":\"" + REASON + "\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(get("/api/admin/members/" + userId + "/history").session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    assertThat(jdbc.queryForObject("SELECT name FROM member WHERE id = ?", String.class, userId))
        .isEqualTo("김농부");
  }

  private ResultActions patch(long id, String body) throws Exception {
    return mockMvc.perform(
        withToken(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                    "/api/admin/members/" + id))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private JsonNode changes() {
    return json.readTree(
        jdbc.queryForObject(
            "SELECT changes FROM member_history WHERE member_id = ?", String.class, userId));
  }

  private int historyCount() {
    return historyCount(userId);
  }

  private int historyCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM member_history WHERE member_id = ?", Integer.class, memberId);
  }

  private void insertHistory(long memberId, String reason, LocalDateTime createdAt) {
    jdbc.update(
        "INSERT INTO member_history (member_id, admin_id, action, changes, reason, created_at)"
            + " VALUES (?, ?, 'UPDATE', ?, ?, ?)",
        memberId,
        adminId,
        "{\"name\":{\"before\":\"김이전\",\"after\":\"박이후\"}}",
        reason,
        createdAt);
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
