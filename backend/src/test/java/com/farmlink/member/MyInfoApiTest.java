package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.dto.MemberInputRules;
import com.farmlink.member.service.PasswordAttemptLimiter;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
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
class MyInfoApiTest extends IntegrationTestBase {

  private static final String EMAIL = "kim@farm.com";
  private static final String ME = "/api/members/me";
  private static final String PASSWORD_PATH = "/api/members/me/password";
  private static final String NEW_PASSWORD = "newfarm5678";

  static Stream<String> invalidPasswords() {
    return Stream.of(
        "abc1234", "a1" + "a".repeat(63), "abcdefgh", "12345678", "farm 1234", "farm1234한");
  }

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PasswordAttemptLimiter attemptLimiter;

  @AfterEach
  void clearAttempts() {
    attemptLimiter.clear(EMAIL, null);
  }

  @Test
  @DisplayName("[MEM-03] 로그인한 USER가 내 정보를 조회하면 200이고 본인 정보가 온다")
  void getMeAsUser() throws Exception {
    long id = insert(EMAIL, "USER");
    jdbc.update("UPDATE member SET region_code = '46' WHERE id = ?", id);

    mockMvc
        .perform(get(ME).session(login(EMAIL)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.email").value(EMAIL))
        .andExpect(jsonPath("$.name").value("김농부"))
        .andExpect(jsonPath("$.phone").value("010-1234-5678"))
        .andExpect(jsonPath("$.regionCode").value("46"))
        .andExpect(jsonPath("$.gradeCode").value("SPROUT"));
  }

  @Test
  @DisplayName("[MEM-03] 로그인한 ADMIN이 내 정보를 조회하면 200이고 gradeCode가 null이다")
  void getMeAsAdmin() throws Exception {
    insert("admin@farm.com", "ADMIN");

    mockMvc
        .perform(get(ME).session(login("admin@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.memberType").value("ADMIN"))
        .andExpect(jsonPath("$.gradeCode").value(nullValue()));
  }

  @Test
  @DisplayName("[MEM-03] 비로그인이 내 정보를 조회하면 401 UNAUTHORIZED다")
  void getMeAnonymous() throws Exception {
    mockMvc
        .perform(get(ME))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[MEM-03] name·phone·regionCode를 바꾸고 다시 조회하면 바뀐 값이 나온다")
  void updateAll() throws Exception {
    insert(EMAIL, "USER");
    MockHttpSession session = login(EMAIL);

    patchMe(session, "{\"name\":\"박농부\",\"phone\":\"010-9999-0000\",\"regionCode\":\"26\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("박농부"));

    mockMvc
        .perform(get(ME).session(session))
        .andExpect(jsonPath("$.name").value("박농부"))
        .andExpect(jsonPath("$.phone").value("010-9999-0000"))
        .andExpect(jsonPath("$.regionCode").value("26"))
        .andExpect(jsonPath("$.regionName").isNotEmpty());
  }

  @Test
  @DisplayName("[MEM-03] name만 보내면 name만 바뀌고 phone·regionCode는 그대로다")
  void updateNameOnly() throws Exception {
    long id = insert(EMAIL, "USER");
    jdbc.update("UPDATE member SET region_code = '46' WHERE id = ?", id);

    patchMe(login(EMAIL), "{\"name\":\"박농부\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("박농부"))
        .andExpect(jsonPath("$.phone").value("010-1234-5678"))
        .andExpect(jsonPath("$.regionCode").value("46"));
  }

  @Test
  @DisplayName("[MEM-03] ADMIN이 name을 PATCH하면 200이다")
  void updateAsAdmin() throws Exception {
    insert("admin@farm.com", "ADMIN");

    patchMe(login("admin@farm.com"), "{\"name\":\"총괄관리자\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("총괄관리자"));
  }

  @Test
  @DisplayName("[MEM-03] phone·regionCode를 null로 PATCH하면 200이고 phone·regionCode·regionName이 null이다")
  void nullClearsOptionalFields() throws Exception {
    long id = insert(EMAIL, "USER");
    jdbc.update("UPDATE member SET region_code = '46' WHERE id = ?", id);

    patchMe(login(EMAIL), "{\"phone\":null,\"regionCode\":null}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value(nullValue()))
        .andExpect(jsonPath("$.regionCode").value(nullValue()))
        .andExpect(jsonPath("$.regionName").value(nullValue()));
  }

  @Test
  @DisplayName("[MEM-03] name을 null로 PATCH하면 400 INVALID_INPUT(name)이고 값이 바뀌지 않는다")
  void nullNameRejected() throws Exception {
    insert(EMAIL, "USER");

    patchMe(login(EMAIL), "{\"name\":null,\"phone\":null}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("name")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MemberInputRules.REQUIRED));

    assertThat(column("name")).isEqualTo("김농부");
    assertThat(column("phone")).isEqualTo("010-1234-5678");
  }

  @Test
  @DisplayName("[MEM-03] 빈 본문 {}으로 PATCH하면 200이고 현재 값 그대로이며 updated_at이 바뀌지 않는다")
  void emptyBodyChangesNothing() throws Exception {
    insert(EMAIL, "USER");
    Object before = jdbc.queryForObject("SELECT updated_at FROM member", Object.class);

    patchMe(login(EMAIL), "{}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("김농부"))
        .andExpect(jsonPath("$.phone").value("010-1234-5678"));

    assertThat(jdbc.queryForObject("SELECT updated_at FROM member", Object.class))
        .isEqualTo(before);
  }

  @Test
  @DisplayName("[MEM-03] 값이 모두 지금과 같은 PATCH도 200이고 updated_at이 바뀌지 않는다")
  void sameValuesChangeNothing() throws Exception {
    insert(EMAIL, "USER");
    Object before = jdbc.queryForObject("SELECT updated_at FROM member", Object.class);

    patchMe(login(EMAIL), "{\"name\":\"김농부\",\"phone\":\"010-1234-5678\"}")
        .andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT updated_at FROM member", Object.class))
        .isEqualTo(before);
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"name\":\"김\"}", "{\"name\":\"가나다라마바사아자차카타파하가나다라마바사\"}"})
  @DisplayName("[MEM-03] PRD 6절 길이를 어긴 name은 400 INVALID_INPUT(name)이고 길이 문구다")
  void invalidName(String body) throws Exception {
    insert(EMAIL, "USER");

    patchMe(login(EMAIL), body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("name")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MemberInputRules.NAME_MESSAGE));
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"name\":\"관리자\"}", "{\"name\":\"탈퇴회원 \"}"})
  @DisplayName("[MEM-03] 관리자나 탈퇴회원으로 이름을 바꾸면 400 INVALID_INPUT(name, 금지 이름 문구)이고 값이 바뀌지 않는다")
  void reservedName(String body) throws Exception {
    insert(EMAIL, "USER");

    patchMe(login(EMAIL), body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("name")))
        .andExpect(
            jsonPath("$.fieldErrors[0].message").value(MemberInputRules.RESERVED_NAME_MESSAGE));

    assertThat(column("name")).isEqualTo("김농부");
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"name\":\"\"}", "{\"name\":\"   \"}"})
  @DisplayName("[MEM-03] 빈 문자열이나 공백만 있는 name은 400 INVALID_INPUT(name)이고 필수 문구이며 값이 바뀌지 않는다")
  void blankName(String body) throws Exception {
    insert(EMAIL, "USER");

    patchMe(login(EMAIL), body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("name")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MemberInputRules.REQUIRED));

    assertThat(column("name")).isEqualTo("김농부");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"phone\":\"\"}",
        "{\"phone\":\"01012345678\"}",
        "{\"phone\":\"011-1234-5678\"}"
      })
  @DisplayName("[MEM-03] PRD 6절을 어긴 phone은 400 INVALID_INPUT(phone)이다")
  void invalidPhone(String body) throws Exception {
    insert(EMAIL, "USER");

    patchMe(login(EMAIL), body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("phone")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MemberInputRules.PHONE_MESSAGE));
  }

  @ParameterizedTest
  @ValueSource(strings = {"26", "99"})
  @DisplayName("[MEM-03] use_yn=N이거나 없는 regionCode는 400 INVALID_INPUT(regionCode)이다")
  void invalidRegion(String regionCode) throws Exception {
    insert(EMAIL, "USER");
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '26'");

    patchMe(login(EMAIL), "{\"regionCode\":\"" + regionCode + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("regionCode")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("선택할 수 없는 값입니다. 목록에서 다시 고르세요."));
  }

  @Test
  @DisplayName("[MEM-03] 올바른 현재 비밀번호와 새 비밀번호면 204이고 새 비밀번호로 로그인되며 옛 비밀번호는 401이다")
  void changePassword() throws Exception {
    insert(EMAIL, "USER");

    changePassword(login(EMAIL), PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

    loginRequest(EMAIL, NEW_PASSWORD).andExpect(status().isOk());
    loginRequest(EMAIL, PASSWORD)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호를 바꾸면 같은 회원의 다른 세션은 401 UNAUTHORIZED가 된다")
  void changePasswordExpiresOtherSessions() throws Exception {
    insert(EMAIL, "USER");
    MockHttpSession other = login(EMAIL);

    changePassword(login(EMAIL), PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

    mockMvc
        .perform(get(ME).session(other))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호를 바꾼 요청의 세션은 그대로 쓸 수 있다")
  void changePasswordKeepsCurrentSession() throws Exception {
    insert(EMAIL, "USER");
    MockHttpSession current = login(EMAIL);

    changePassword(current, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

    mockMvc.perform(get(ME).session(current)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호 변경은 다른 회원의 세션을 만료하지 않는다")
  void changePasswordKeepsOtherMembersSessions() throws Exception {
    insert(EMAIL, "USER");
    insert("lee@farm.com", "USER");
    MockHttpSession otherMember = login("lee@farm.com");

    changePassword(login(EMAIL), PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

    mockMvc.perform(get(ME).session(otherMember)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-03] name과 phone이 함께 틀리면 400 INVALID_INPUT이고 fieldErrors에 둘 다 있다")
  void invalidNameAndPhoneReportedTogether() throws Exception {
    insert(EMAIL, "USER");

    patchMe(login(EMAIL), "{\"name\":\"김\",\"phone\":\"0101234\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("name", "phone")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MemberInputRules.NAME_MESSAGE))
        .andExpect(jsonPath("$.fieldErrors[1].message").value(MemberInputRules.PHONE_MESSAGE));
  }

  @Test
  @DisplayName("[MEM-03] 틀린 현재 비밀번호는 400 INVALID_INPUT(currentPassword)이고 비밀번호가 바뀌지 않는다")
  void wrongCurrentPassword() throws Exception {
    insert(EMAIL, "USER");

    changePassword(login(EMAIL), "wrong1234", NEW_PASSWORD)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("currentPassword")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("현재 비밀번호가 맞지 않습니다."));

    loginRequest(EMAIL, PASSWORD).andExpect(status().isOk());
  }

  @Test
  @DisplayName(
      "[MEM-03] 새 비밀번호가 현재 비밀번호와 같으면 400 INVALID_INPUT(newPassword)이고 credential_version이 그대로다")
  void sameNewPassword() throws Exception {
    long id = insert(EMAIL, "USER");

    changePassword(login(EMAIL), PASSWORD, PASSWORD)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("newPassword")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("현재 비밀번호와 다른 비밀번호를 입력하세요."));

    assertThat(
            jdbc.queryForObject(
                "SELECT credential_version FROM member WHERE id = ?", Integer.class, id))
        .isZero();
  }

  @ParameterizedTest
  @MethodSource("invalidPasswords")
  @DisplayName("[MEM-03] PRD 6절 password 규칙을 어긴 새 비밀번호는 400 INVALID_INPUT(newPassword)이다")
  void invalidNewPassword(String newPassword) throws Exception {
    insert(EMAIL, "USER");

    changePassword(login(EMAIL), PASSWORD, newPassword)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("newPassword")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MemberInputRules.PASSWORD_MESSAGE));
  }

  @Test
  @DisplayName("[MEM-03] ADMIN이 비밀번호를 변경하면 204다")
  void adminChangesPassword() throws Exception {
    insert("admin@farm.com", "ADMIN");

    changePassword(login("admin@farm.com"), PASSWORD, NEW_PASSWORD)
        .andExpect(status().isNoContent());
  }

  @Test
  @DisplayName("[MEM-03] 토큰 없이 PATCH하면 403 CSRF_INVALID다")
  void patchWithoutCsrfToken() throws Exception {
    insert(EMAIL, "USER");

    mockMvc
        .perform(
            patch(ME)
                .session(login(EMAIL))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"박농부\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    assertThat(column("name")).isEqualTo("김농부");
  }

  private long insert(String email, String memberType) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, memberType, "ACTIVE");
  }

  private String column(String name) {
    return jdbc.queryForObject("SELECT " + name + " FROM member", String.class);
  }

  private ResultActions loginRequest(String email, String password) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/login"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        loginRequest(email, PASSWORD)
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }

  private ResultActions patchMe(MockHttpSession session, String body) throws Exception {
    return mockMvc.perform(
        withToken(patch(ME))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions changePassword(MockHttpSession session, String current, String next)
      throws Exception {
    return mockMvc.perform(
        withToken(patch(PASSWORD_PATH))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next)));
  }
}
