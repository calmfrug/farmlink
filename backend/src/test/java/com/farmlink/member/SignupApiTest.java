package com.farmlink.member;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class SignupApiTest extends IntegrationTestBase {

  static Stream<String> invalidEmails() {
    return Stream.of("   ", "not-an-email", emailOfLength(101));
  }

  static Stream<String> invalidPasswords() {
    return Stream.of(
        "abc1234", passwordOfLength(65), "abcdefgh", "12345678", "farm 1234", "farm1234한");
  }

  static Stream<String> boundaryPasswords() {
    return Stream.of("farm1234", passwordOfLength(64));
  }

  private static String emailOfLength(int length) {
    String local = "a".repeat(64);
    return local + "@" + "b".repeat(length - local.length() - ".com".length() - 1) + ".com";
  }

  private static String passwordOfLength(int length) {
    return "a1" + "a".repeat(length - 2);
  }

  private static final String EMAIL = "kim@farm.com";
  private static final String PASSWORD = "farm1234";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  @Test
  @DisplayName("[MEM-01] 유효한 입력으로 가입하면 201이고 USER·ACTIVE·SPROUT 회원이다")
  void signupCreatesActiveSproutUser() throws Exception {
    signup(body())
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").isNumber())
        .andExpect(jsonPath("$.email").value(EMAIL))
        .andExpect(jsonPath("$.name").value("김농부"))
        .andExpect(jsonPath("$.phone").value("010-1234-5678"))
        .andExpect(jsonPath("$.memberType").value("USER"))
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.gradeCode").value("SPROUT"))
        .andExpect(jsonPath("$.gradeName").value("새싹"))
        .andExpect(jsonPath("$.gradeLockedUntil").value(nullValue()))
        .andExpect(jsonPath("$.createdAt").value(org.hamcrest.Matchers.endsWith("+09:00")));
  }

  @Test
  @DisplayName("[MEM-01] 비밀번호는 평문이 아닌 BCrypt 해시로 저장한다")
  void passwordIsStoredAsBcrypt() throws Exception {
    signup(body()).andExpect(status().isCreated());

    String stored = column("password", String.class);

    assertThat(stored).isNotEqualTo(PASSWORD).startsWith("$2");
    assertThat(passwordEncoder.matches(PASSWORD, stored)).isTrue();
  }

  @Test
  @DisplayName("[MEM-01] 응답에 password가 없고 세션을 만들지 않는다")
  void responseHidesPasswordAndCreatesNoSession() throws Exception {
    var result =
        signup(body())
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.password").doesNotExist())
            .andReturn();

    assertThat(result.getRequest().getSession(false)).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {EMAIL, "KIM@farm.com"})
  @DisplayName("[MEM-01] 이미 가입한 이메일은 대소문자가 달라도 409 DUPLICATE(email)다")
  void duplicateEmail(String second) throws Exception {
    signup(body()).andExpect(status().isCreated());

    signup(body("email", second))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.message").value("이미 가입된 이메일입니다."))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("email"));
  }

  @Test
  @DisplayName("[MEM-01] 악센트만 다른 이메일은 다른 이메일이다")
  void accentedEmailIsDistinct() throws Exception {
    signup(body("email", "k\u00edm@farm.com")).andExpect(status().isCreated());

    signup(body()).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[MEM-01] 이메일은 앞뒤 공백을 지우고 소문자로 저장한다")
  void emailIsNormalized() throws Exception {
    signup(body("email", " Kim@Farm.COM "))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.email").value(EMAIL));

    assertThat(column("email", String.class)).isEqualTo(EMAIL);
  }

  @ParameterizedTest
  @NullSource
  @MethodSource("invalidEmails")
  @DisplayName("[MEM-01] 형식이 틀리거나 100자를 넘는 email은 400(email)이다")
  void invalidEmail(String email) throws Exception {
    expectInvalid(body("email", email), "email");
  }

  @ParameterizedTest
  @NullSource
  @MethodSource("invalidPasswords")
  @DisplayName("[MEM-01] 길이·구성·허용 문자를 어긴 password는 400(password)이다")
  void invalidPassword(String password) throws Exception {
    expectInvalid(body("password", password), "password");
  }

  @ParameterizedTest
  @MethodSource("boundaryPasswords")
  @DisplayName("[MEM-01] 최소·최대 길이 password는 201이다")
  void passwordBoundaries(String password) throws Exception {
    signup(body("password", password)).andExpect(status().isCreated());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"김", "가나다라마바사아자차카타파하가나다라마바사"})
  @DisplayName("[MEM-01] 2~20자가 아닌 name은 400(name)이다")
  void invalidName(String name) throws Exception {
    expectInvalid(body("name", name), "name");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"01012345678", "011-1234-5678", "010-123-5678"})
  @DisplayName("[MEM-01] 형식이 아니거나 없는 phone은 400(phone)이다")
  void invalidPhone(String phone) throws Exception {
    expectInvalid(body("phone", phone), "phone");
  }

  @Test
  @DisplayName("[MEM-01] 여러 필드가 틀리면 fieldErrors에 모두 담는다")
  void allInvalidFieldsAreReported() throws Exception {
    Map<String, String> body = body("email", "x");
    body.put("password", "x");
    body.put("name", "x");
    body.put("phone", "x");

    signup(body)
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.fieldErrors[*].field")
                .value(containsInAnyOrder("email", "password", "name", "phone")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"26", "99", ""})
  @DisplayName("[MEM-01] 사용 안 함이거나 없는 REGION 코드는 400(regionCode)이다")
  void invalidRegionCode(String regionCode) throws Exception {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '26'");

    expectInvalid(body("regionCode", regionCode), "regionCode");
  }

  @Test
  @DisplayName("[MEM-01] 이메일이 중복이어도 regionCode가 틀리면 400이 먼저다")
  void inputCheckComesBeforeDuplicate() throws Exception {
    signup(body()).andExpect(status().isCreated());

    expectInvalid(body("regionCode", "99"), "regionCode");
  }

  @Test
  @DisplayName("[MEM-01] regionCode가 없으면 201이고 regionCode·regionName이 null이다")
  void regionIsOptional() throws Exception {
    signup(body())
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.regionCode").value(nullValue()))
        .andExpect(jsonPath("$.regionName").value(nullValue()));
  }

  @Test
  @DisplayName("[MEM-01] regionCode 46이면 regionName이 전남이다")
  void regionNameIsFilled() throws Exception {
    signup(body("regionCode", "46"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.regionCode").value("46"))
        .andExpect(jsonPath("$.regionName").value("전남"))
        .andExpect(jsonPath("$.createdAt").value(startsWith("20")));
  }

  @Test
  @DisplayName("[GRD-01] 가입한 회원의 등급은 SPROUT이고 잠금일이 없다")
  void newMemberIsSprout() throws Exception {
    signup(body()).andExpect(status().isCreated());

    assertThat(column("grade_code", String.class)).isEqualTo("SPROUT");
    assertThat(column("grade_locked_until", java.sql.Date.class)).isNull();
  }

  private static Map<String, String> body() {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("email", EMAIL);
    body.put("password", PASSWORD);
    body.put("name", "김농부");
    body.put("phone", "010-1234-5678");
    return body;
  }

  private static Map<String, String> body(String field, String value) {
    Map<String, String> body = body();
    body.put(field, value);
    return body;
  }

  private ResultActions signup(Map<String, String> body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/signup"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(JsonMapper.shared().writeValueAsString(body)));
  }

  private void expectInvalid(Map<String, String> body, String field) throws Exception {
    signup(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(containsInAnyOrder(field)));
  }

  private <T> T column(String name, Class<T> type) {
    return jdbc.queryForObject("SELECT " + name + " FROM member", type);
  }
}
