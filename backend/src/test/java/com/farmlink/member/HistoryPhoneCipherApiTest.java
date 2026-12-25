package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.member.dto.WithdrawRequest;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class HistoryPhoneCipherApiTest extends IntegrationTestBase {

  private static final String ADMIN_EMAIL = "history-admin@farm.com";
  private static final String TARGET_EMAIL = "history-target@farm.com";
  private static final String REASON = "오프라인 신청서로 접수한 회원";
  private static final String UPDATE_REASON = "본인 요청으로 정보를 정정함";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PhoneCipher phoneCipher;
  @Autowired MemberAccountService accountService;

  private final JsonMapper json = JsonMapper.builder().build();

  @Test
  @DisplayName(
      "[PRV-01] Given 관리자가 회원을 등록, When DB changes와 이력 API를 조회, Then DB phone.after는 v1: 암호문이고 email·name은 평문이며 이력 API는 이름·이메일·전화번호를 가려서 준다")
  void adminCreateStoresCipherPhoneAndHistoryApiReturnsMaskedPhone() throws Exception {
    MockHttpSession admin = adminSession();

    createTarget(admin, "010-1111-2222").andExpect(status().isCreated());
    long targetId = memberId(TARGET_EMAIL);
    String rawChanges = latestHistoryChanges(targetId, "CREATE");
    JsonNode changes = json.readTree(rawChanges);

    assertThat(changes.get("email").get("after").asString()).isEqualTo(TARGET_EMAIL);
    assertThat(changes.get("name").get("after").asString()).isEqualTo("박농부");
    String storedPhone = changes.get("phone").get("after").asString();
    assertThat(storedPhone).startsWith("v1:").doesNotContain("010-1111-2222");
    assertThat(phoneCipher.decrypt(storedPhone)).isEqualTo("010-1111-2222");
    assertThat(rawChanges).doesNotContain("010-1111-2222");

    mockMvc
        .perform(get("/api/admin/members/" + targetId + "/history").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].action").value("CREATE"))
        .andExpect(jsonPath("$.content[0].changes.email.after").value("hi***@farm.com"))
        .andExpect(jsonPath("$.content[0].changes.name.after").value("박*부"))
        .andExpect(jsonPath("$.content[0].changes.phone.after").value("***-****-2222"));
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 관리자가 회원 전화번호를 수정하고 null로 지움, When DB changes와 이력 API를 조회, Then DB phone은 v1: 암호문과 null이고 이력 API before·after는 가린 값과 null이다")
  void adminUpdateStoresCipherPhoneAndHistoryApiReturnsMaskedPhone() throws Exception {
    MockHttpSession admin = adminSession();
    createTarget(admin, "010-1111-2222").andExpect(status().isCreated());
    long targetId = memberId(TARGET_EMAIL);

    mockMvc
        .perform(
            withToken(patch("/api/admin/members/" + targetId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"010-9999-8888\",\"reason\":\"" + UPDATE_REASON + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("***-****-8888"));
    String rawChanges = latestHistoryChanges(targetId, "UPDATE");
    JsonNode changes = json.readTree(rawChanges);
    String storedBefore = changes.get("phone").get("before").asString();
    String storedAfter = changes.get("phone").get("after").asString();
    assertThat(storedBefore).startsWith("v1:").doesNotContain("010-1111-2222");
    assertThat(storedAfter).startsWith("v1:").doesNotContain("010-9999-8888");
    assertThat(phoneCipher.decrypt(storedBefore)).isEqualTo("010-1111-2222");
    assertThat(phoneCipher.decrypt(storedAfter)).isEqualTo("010-9999-8888");

    mockMvc
        .perform(get("/api/admin/members/" + targetId + "/history").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].action").value("UPDATE"))
        .andExpect(jsonPath("$.content[0].changes.phone.before").value("***-****-2222"))
        .andExpect(jsonPath("$.content[0].changes.phone.after").value("***-****-8888"));

    mockMvc
        .perform(
            withToken(patch("/api/admin/members/" + targetId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":null,\"reason\":\"" + UPDATE_REASON + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value(nullValue()));
    JsonNode cleared = json.readTree(latestHistoryChanges(targetId, "UPDATE"));
    assertThat(cleared.get("phone").get("before").asString()).startsWith("v1:");
    assertThat(phoneCipher.decrypt(cleared.get("phone").get("before").asString()))
        .isEqualTo("010-9999-8888");
    assertThat(cleared.get("phone").get("after").isNull()).isTrue();

    mockMvc
        .perform(get("/api/admin/members/" + targetId + "/history").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].changes.phone.before").value("***-****-8888"))
        .andExpect(jsonPath("$.content[0].changes.phone.after").value(nullValue()));
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 평문 phone이 든 이력 행, When 이력 API를 조회, Then phone before·after가 가린 값으로 읽힌다")
  void plaintextHistoryRowIsReadable() throws Exception {
    MockHttpSession admin = adminSession();
    long targetId = MemberFixture.insert(jdbc, passwordEncoder, TARGET_EMAIL, "USER", "ACTIVE");
    jdbc.update(
        "INSERT INTO member_history (member_id, admin_id, action, changes, reason, created_at)"
            + " VALUES (?, ?, 'UPDATE', ?, ?, '2026-12-01 09:00:00')",
        targetId,
        jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, ADMIN_EMAIL),
        "{\"phone\":{\"before\":\"010-1111-1111\",\"after\":\"010-2222-2222\"}}",
        UPDATE_REASON);

    mockMvc
        .perform(get("/api/admin/members/" + targetId + "/history").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].changes.phone.before").value("***-****-1111"))
        .andExpect(jsonPath("$.content[0].changes.phone.after").value("***-****-2222"));
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 암호화된 phone이 든 이력의 회원이 탈퇴, When DB changes를 조회, Then phone 값은 null이고 키는 남는다")
  void withdrawClearsEncryptedHistoryPhoneAndKeepsKeys() throws Exception {
    MockHttpSession admin = adminSession();
    createTarget(admin, "010-1111-2222").andExpect(status().isCreated());
    long targetId = memberId(TARGET_EMAIL);

    accountService.withdraw(targetId, new WithdrawRequest("farm5678"), "127.0.0.1");

    JsonNode changes = json.readTree(latestHistoryChanges(targetId, "CREATE"));
    assertThat(changes.propertyNames())
        .containsExactlyInAnyOrder(
            "email", "name", "phone", "regionCode", "memberType", "gradeCode");
    assertThat(changes.get("phone").has("after")).isTrue();
    assertThat(changes.get("phone").get("after").isNull()).isTrue();
    assertThat(changes.get("email").has("after")).isTrue();
    assertThat(changes.get("email").get("after").isNull()).isTrue();
    assertThat(changes.get("name").get("after").isNull()).isTrue();
  }

  private MockHttpSession adminSession() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    return login(ADMIN_EMAIL, PASSWORD);
  }

  private ResultActions createTarget(MockHttpSession admin, String phone) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members"))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"email\":\""
                    + TARGET_EMAIL
                    + "\",\"password\":\"farm5678\",\"name\":\"박농부\",\"phone\":\""
                    + phone
                    + "\",\"memberType\":\"USER\",\"reason\":\""
                    + REASON
                    + "\"}"));
  }

  private String latestHistoryChanges(long memberId, String action) {
    return jdbc.queryForObject(
        "SELECT changes FROM member_history WHERE member_id = ? AND action = ?"
            + " ORDER BY id DESC LIMIT 1",
        String.class,
        memberId,
        action);
  }

  private long memberId(String email) {
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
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
