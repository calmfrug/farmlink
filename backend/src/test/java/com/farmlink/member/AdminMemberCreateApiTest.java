package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
class AdminMemberCreateApiTest extends IntegrationTestBase {

  private static final String REASON = "오프라인 신청서로 접수한 회원";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String EMAIL_MESSAGE = "이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.";
  private static final String PASSWORD_MESSAGE =
      "비밀번호는 8~64자이고 영문과 숫자를 모두 넣어야 합니다. 공백과 한글 없이 영문, 숫자, 특수문자로 입력하세요.";
  private static final String NAME_MESSAGE = "이름은 2~20자로 입력하세요.";
  private static final String RESERVED_NAME_MESSAGE = "이 이름은 쓸 수 없습니다. 다른 이름을 입력하세요.";
  private static final String PHONE_MESSAGE = "연락처 형식이 맞지 않습니다. 010-0000-0000처럼 입력하세요.";
  private static final String CODE_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";
  private static final String REASON_MESSAGE = "사유는 2~500자로 입력하세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PhoneCipher phoneCipher;

  private final JsonMapper json = JsonMapper.builder().build();
  private MockHttpSession admin;
  private long adminId;

  @BeforeEach
  void setUp() throws Exception {
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("admin@farm.com", PASSWORD);
  }

  @Test
  @DisplayName("[MEM-07] memberType USER와 reason으로 등록하면 201이고 status ACTIVE, gradeCode SPROUT다")
  void createsUser() throws Exception {
    create(body())
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").isNumber())
        .andExpect(jsonPath("$.email").value("ne***@farm.com"))
        .andExpect(jsonPath("$.memberType").value("USER"))
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.gradeCode").value("SPROUT"));
  }

  @Test
  @DisplayName("[MEM-07] memberType ADMIN으로 등록하면 201이고 gradeCode가 null이다")
  void createsAdmin() throws Exception {
    create(body("memberType", "ADMIN"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.memberType").value("ADMIN"))
        .andExpect(jsonPath("$.gradeCode").value(org.hamcrest.Matchers.nullValue()));

    assertThat(column("grade_code", String.class)).isNull();
  }

  @Test
  @DisplayName("[MEM-07] ADMIN으로 등록한 계정은 비밀번호를 바꾸기 전에는 GET /api/admin/members가 403이고, 바꾸면 200이다")
  void createdAdminCanUseAdminApi() throws Exception {
    create(body("memberType", "ADMIN")).andExpect(status().isCreated());

    MockHttpSession created = login("new@farm.com", "farm5678");
    mockMvc
        .perform(get("/api/admin/members").session(created))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
    changePassword(created, "farm5678", "newfarm1234");

    mockMvc.perform(get("/api/admin/members").session(created)).andExpect(status().isOk());
  }

  @Test
  @DisplayName(
      "[MEM-07] 관리자가 정한 비밀번호로 로그인하면 passwordChangeRequired가 true이고, 바꾸기 전에는 다른 요청이 403 PASSWORD_CHANGE_REQUIRED이며 바꾸면 같은 세션으로 쓴다")
  void createdMemberMustChangePassword() throws Exception {
    create(body()).andExpect(status().isCreated());
    assertThat(column("temporary_password_expires_at", Object.class)).isNull();

    MockHttpSession created = login("new@farm.com", "farm5678");

    mockMvc
        .perform(get("/api/members/me").session(created))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.passwordChangeRequired").value(true));
    mockMvc
        .perform(get("/api/notifications/unread-count").session(created))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
    changePassword(created, "farm5678", "newfarm1234");
    mockMvc
        .perform(get("/api/notifications/unread-count").session(created))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-07] 등록하면 member_history에 CREATE, admin_id, reason이 남고 changes는 after만 가진다")
  void recordsCreateHistory() throws Exception {
    create(body("regionCode", "46")).andExpect(status().isCreated());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT admin_id, action, reason, changes FROM member_history WHERE member_id = ?",
            memberId());
    assertThat(row.get("action")).isEqualTo("CREATE");
    assertThat(((Number) row.get("admin_id")).longValue()).isEqualTo(adminId);
    assertThat(row.get("reason")).isEqualTo(REASON);
    JsonNode changes = json.readTree(row.get("changes").toString());
    assertThat(changes.propertyNames())
        .containsExactlyInAnyOrder(
            "email", "name", "phone", "regionCode", "memberType", "gradeCode");
    assertThat(changes.get("email").get("after").asString()).isEqualTo("new@farm.com");
    assertThat(changes.get("name").get("after").asString()).isEqualTo("박농부");
    String storedPhone = changes.get("phone").get("after").asString();
    assertThat(storedPhone).startsWith("v1:").doesNotContain("010-1111-2222");
    assertThat(phoneCipher.decrypt(storedPhone)).isEqualTo("010-1111-2222");
    assertThat(changes.get("regionCode").get("after").asString()).isEqualTo("46");
    assertThat(changes.get("memberType").get("after").asString()).isEqualTo("USER");
    assertThat(changes.get("gradeCode").get("after").asString()).isEqualTo("SPROUT");
    changes.forEach(change -> assertThat(change.propertyNames()).containsExactly("after"));
  }

  @Test
  @DisplayName("[MEM-07] ADMIN과 regionCode 없는 등록의 changes는 gradeCode와 regionCode 키를 null after로 둔다")
  void nullValuesKeepKeys() throws Exception {
    create(body("memberType", "ADMIN")).andExpect(status().isCreated());

    String changes =
        jdbc.queryForObject(
            "SELECT changes FROM member_history WHERE member_id = ?", String.class, memberId());
    JsonNode node = json.readTree(changes);
    assertThat(node.get("gradeCode").has("after")).isTrue();
    assertThat(node.get("gradeCode").get("after").isNull()).isTrue();
    assertThat(node.get("regionCode").get("after").isNull()).isTrue();
  }

  @Test
  @DisplayName("[MEM-07] 앞뒤 공백과 대문자 이메일은 소문자로 정규화해 저장하고 응답한다")
  void normalizesEmail() throws Exception {
    create(body("email", " New@Farm.com "))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.email").value("ne***@farm.com"));

    assertThat(column("email", String.class)).isEqualTo("new@farm.com");
  }

  @Test
  @DisplayName("[MEM-07] 정규화한 이메일이 이미 있으면 409 DUPLICATE(email)이고 이력이 생기지 않는다")
  void duplicateEmail() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "new@farm.com", "USER", "ACTIVE");
    int before = historyCount();

    create(body("email", " New@Farm.com "))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("email"));

    assertThat(historyCount()).isEqualTo(before);
  }

  @Test
  @DisplayName("[MEM-07] 비밀번호는 요청 값과 일치하는 BCrypt 해시로 저장한다")
  void passwordIsBcrypt() throws Exception {
    create(body()).andExpect(status().isCreated());

    String stored = column("password", String.class);

    assertThat(stored).startsWith("$2");
    assertThat(passwordEncoder.matches("farm5678", stored)).isTrue();
  }

  @Test
  @DisplayName("[MEM-07] reason이 없으면 400 INVALID_INPUT(reason)이고 member가 생기지 않는다")
  void reasonRequired() throws Exception {
    create(bodyWithout("reason"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));

    assertThat(memberCountByEmail()).isZero();
  }

  @Test
  @DisplayName("[MEM-07] reason이 2자 미만이면 400 INVALID_INPUT(reason)이다")
  void reasonTooShort() throws Exception {
    create(body("reason", "가"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(REASON_MESSAGE));

    assertThat(memberCountByEmail()).isZero();
  }

  @Test
  @DisplayName("[MEM-07] memberType이 없으면 400 INVALID_INPUT(memberType)이다")
  void memberTypeRequired() throws Exception {
    create(bodyWithout("memberType"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("memberType"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(REQUIRED));

    assertThat(memberCountByEmail()).isZero();
  }

  @Test
  @DisplayName("[MEM-07] memberType이 GUEST이면 400 INVALID_INPUT이다")
  void memberTypeGuest() throws Exception {
    create(body("memberType", "GUEST"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors").isEmpty());

    assertThat(memberCountByEmail()).isZero();
  }

  @Test
  @DisplayName("[MEM-07] (ADR-042) memberType이 숫자 0이면 400 INVALID_INPUT이고 fieldErrors가 빈 배열이다")
  void memberTypeNumber() throws Exception {
    create(body("memberType", "USER").replace("\"memberType\":\"USER\"", "\"memberType\":0"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors").isEmpty());

    assertThat(memberCountByEmail()).isZero();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "email|not-an-email|이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.",
        "password|abcdefgh|비밀번호는 8~64자이고 영문과 숫자를 모두 넣어야 합니다. 공백과 한글 없이 영문, 숫자, 특수문자로 입력하세요.",
        "name|가|이름은 2~20자로 입력하세요.",
        "phone|01012345678|연락처 형식이 맞지 않습니다. 010-0000-0000처럼 입력하세요."
      })
  @DisplayName("[MEM-07] PRD 6절을 어긴 email, password, name, phone은 400 INVALID_INPUT이고 그 field다")
  void invalidFields(String field, String value, String message) throws Exception {
    create(body(field, value))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains(field)))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(message)));

    assertThat(memberCountByEmail()).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"관리자", "탈퇴 회원"})
  @DisplayName("[MEM-07] 관리자나 탈퇴회원 name으로 등록하면 400(name, 금지 이름 문구)이고 회원이 생기지 않는다")
  void reservedName(String name) throws Exception {
    create(body("name", name))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("name")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(RESERVED_NAME_MESSAGE)));

    assertThat(memberCountByEmail()).isZero();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "withdrawn_1@deleted.local",
        "  Kim@DELETED.LOCAL  ",
        "kim@Deleted.Local",
        "withdrawn_1@dele\u00adted.local",
        "withdrawn_1@deleted\u200b.local",
        "홍길동@example.com"
      })
  @DisplayName(
      "[MEM-04] 정규화한 email이 @deleted.local로 끝나거나 ASCII 출력 문자 밖의 문자를 담으면 관리자 회원 등록은 400(email, 형식 문구)이고 회원이 생기지 않는다")
  void reservedWithdrawnDomain(String email) throws Exception {
    Integer membersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class);

    create(body("email", email))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("email")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(EMAIL_MESSAGE)));

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE email LIKE '%@deleted.local'", Integer.class))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class))
        .isEqualTo(membersBefore);
  }

  @Test
  @DisplayName("[MEM-07] use_yn=N regionCode는 400 INVALID_INPUT(regionCode)이다")
  void inactiveRegionCode() throws Exception {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '26'");

    create(body("regionCode", "26"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("regionCode"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(CODE_MESSAGE));

    assertThat(memberCountByEmail()).isZero();
  }

  @Test
  @DisplayName("[MEM-07] 로그인한 USER가 등록하면 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");
    MockHttpSession user = login("user@farm.com", PASSWORD);

    mockMvc
        .perform(
            withToken(post("/api/admin/members"))
                .session(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(memberCountByEmail()).isZero();
  }

  @Test
  @DisplayName("[MEM-08] 등록 이력의 changes에는 password 키나 비밀번호 해시 값이 없다")
  void changesHaveNoPassword() throws Exception {
    create(body()).andExpect(status().isCreated());

    String changes =
        jdbc.queryForObject(
            "SELECT changes FROM member_history WHERE member_id = ?", String.class, memberId());
    String hash = column("password", String.class);
    assertThat(changes).contains("\"email\"").contains("new@farm.com");
    assertThat(changes).doesNotContain("password").doesNotContain(hash).doesNotContain("farm5678");
  }

  @Test
  @DisplayName("[MEM-08] 등록 응답 본문에 password가 없다")
  void responseHasNoPassword() throws Exception {
    create(body())
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.email").value("ne***@farm.com"))
        .andExpect(jsonPath("$.password").doesNotExist());
  }

  private ResultActions create(String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members"))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private Map<String, String> fields() {
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("email", "new@farm.com");
    fields.put("password", "farm5678");
    fields.put("name", "박농부");
    fields.put("phone", "010-1111-2222");
    fields.put("memberType", "USER");
    fields.put("reason", REASON);
    return fields;
  }

  private String body() {
    return json.writeValueAsString(fields());
  }

  private String body(String key, String value) {
    Map<String, String> fields = fields();
    fields.put(key, value);
    return json.writeValueAsString(fields);
  }

  private String bodyWithout(String key) {
    Map<String, String> fields = fields();
    fields.remove(key);
    return json.writeValueAsString(fields);
  }

  private long memberId() {
    return jdbc.queryForObject("SELECT id FROM member WHERE email = 'new@farm.com'", Long.class);
  }

  private <T> T column(String column, Class<T> type) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM member WHERE email = 'new@farm.com'", type);
  }

  private int memberCountByEmail() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM member WHERE email = 'new@farm.com'", Integer.class);
  }

  private int historyCount() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM member_history", Integer.class);
  }

  private void changePassword(MockHttpSession session, String current, String next)
      throws Exception {
    mockMvc
        .perform(
            withToken(patch("/api/members/me/password"))
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next)))
        .andExpect(status().isNoContent());
  }

  private MockHttpSession login(String email, String password) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
