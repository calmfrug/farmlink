package com.farmlink.member;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.service.SignupLimiter;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.util.LinkedHashMap;
import java.util.List;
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

  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String EMAIL_MESSAGE = "이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.";
  private static final String PASSWORD_MESSAGE =
      "비밀번호는 8~64자이고 영문과 숫자를 모두 넣어야 합니다. 공백과 한글 없이 영문, 숫자, 특수문자로 입력하세요.";
  private static final String NAME_MESSAGE = "이름은 2~20자로 입력하세요.";
  private static final String RESERVED_NAME_MESSAGE = "이 이름은 쓸 수 없습니다. 다른 이름을 입력하세요.";
  private static final String PHONE_MESSAGE = "연락처 형식이 맞지 않습니다. 010-0000-0000처럼 입력하세요.";
  private static final String CODE_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";
  private static final String TERMS_MESSAGE = "이용약관에 동의해야 가입할 수 있습니다.";
  private static final String PRIVACY_MESSAGE = "개인정보 수집·이용에 동의해야 가입할 수 있습니다.";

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
  @Autowired SignupLimiter signupLimiter;
  @Autowired SignupLimitProperties signupLimit;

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
  @DisplayName("[MEM-01] 악센트만 다른 이메일의 회원이 있어도 가입은 201이다")
  void accentedEmailIsDistinct() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "k\u00edm@farm.com", "USER", "ACTIVE");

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
    expectInvalid(
        body("email", email), "email", email == null || email.isBlank() ? REQUIRED : EMAIL_MESSAGE);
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
      "[MEM-04] 정규화한 email이 @deleted.local로 끝나거나 ASCII 출력 문자 밖의 문자를 담으면 가입은 400(email, 형식 문구)이고 회원이 생기지 않는다")
  void reservedWithdrawnDomain(String email) throws Exception {
    Integer membersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class);

    expectInvalid(body("email", email), "email", EMAIL_MESSAGE);

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE email LIKE '%@deleted.local'", Integer.class))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class))
        .isEqualTo(membersBefore);
  }

  @ParameterizedTest
  @NullSource
  @MethodSource("invalidPasswords")
  @DisplayName("[MEM-01] 길이·구성·허용 문자를 어긴 password는 400(password)이다")
  void invalidPassword(String password) throws Exception {
    expectInvalid(
        body("password", password), "password", password == null ? REQUIRED : PASSWORD_MESSAGE);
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
    expectInvalid(body("name", name), "name", name == null ? REQUIRED : NAME_MESSAGE);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "관리자",
        "탈퇴회원",
        " 관 리 자 ",
        "탈퇴\u200b회원",
        "\u1100\u116a\u11ab\u1105\u1175\u110c\u1161",
        "\u1100\u200b\u116a\u11ab\u1105 \u1175\u110c\u1161"
      })
  @DisplayName("[MEM-01] 공백과 보이지 않는 문자를 지우면 관리자나 탈퇴회원인 name은 400(name, 금지 이름 문구)이고 회원이 생기지 않는다")
  void reservedName(String name) throws Exception {
    Integer membersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class);

    expectInvalid(body("name", name), "name", RESERVED_NAME_MESSAGE);

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class))
        .isEqualTo(membersBefore);
  }

  @Test
  @DisplayName("[MEM-01] 21자 이상이면서 공백을 지우면 금지 이름인 name은 길이 문구 하나만 나온다")
  void tooLongReservedNameReportsLengthOnly() throws Exception {
    signup(body("name", " ".repeat(18) + "관리자"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("name"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(NAME_MESSAGE));
  }

  @ParameterizedTest
  @ValueSource(strings = {"관리자님", "김관리자", "탈퇴회원아님"})
  @DisplayName("[MEM-01] 금지 이름을 일부로 담은 name은 201이다")
  void nameContainingReservedWordIsAllowed(String name) throws Exception {
    signup(body("name", name)).andExpect(status().isCreated());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"01012345678", "011-1234-5678", "010-123-5678"})
  @DisplayName("[MEM-01] 형식이 아니거나 없는 phone은 400(phone)이다")
  void invalidPhone(String phone) throws Exception {
    expectInvalid(body("phone", phone), "phone", phone == null ? REQUIRED : PHONE_MESSAGE);
  }

  @Test
  @DisplayName("[MEM-01] 여러 필드가 틀리면 fieldErrors에 모두 담는다")
  void allInvalidFieldsAreReported() throws Exception {
    Map<String, Object> body = body("email", "x");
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

    expectInvalid(body("regionCode", regionCode), "regionCode", CODE_MESSAGE);
  }

  @Test
  @DisplayName("[MEM-01] 이메일이 중복이어도 regionCode가 틀리면 400이 먼저다")
  void inputCheckComesBeforeDuplicate() throws Exception {
    signup(body()).andExpect(status().isCreated());

    expectInvalid(body("regionCode", "99"), "regionCode", CODE_MESSAGE);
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

  @Test
  @DisplayName("[MEM-10] agreeTerms가 false면 400 INVALID_INPUT(agreeTerms, 동의 문구)이고 회원이 생기지 않는다")
  void termsNotAgreed() throws Exception {
    Integer membersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class);

    expectInvalid(body("agreeTerms", false), "agreeTerms", TERMS_MESSAGE);

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class))
        .isEqualTo(membersBefore);
  }

  @Test
  @DisplayName(
      "[MEM-10] (ADR-042) agreeTerms가 문자열 \"true\"나 숫자 1이면 400 INVALID_INPUT이고 fieldErrors는 빈 배열이며 회원이 생기지 않는다")
  void termsNotJsonBoolean() throws Exception {
    Integer membersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class);

    for (Object value : List.of("true", 1)) {
      signup(body("agreeTerms", value))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors").isEmpty());
    }

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class))
        .isEqualTo(membersBefore);
  }

  @Test
  @DisplayName("[MEM-10] agreePrivacy가 false면 400 INVALID_INPUT(agreePrivacy, 동의 문구)다")
  void privacyNotAgreed() throws Exception {
    expectInvalid(body("agreePrivacy", false), "agreePrivacy", PRIVACY_MESSAGE);
  }

  @Test
  @DisplayName("[MEM-10] agreeTerms가 없으면 400 INVALID_INPUT(agreeTerms, 필수 문구)다")
  void termsMissing() throws Exception {
    expectInvalid(bodyWithout("agreeTerms"), "agreeTerms", REQUIRED);
  }

  @Test
  @DisplayName(
      "[MEM-10] (ADR-042) agreeTerms가 빈 문자열이면 값 없음으로 받아 400 INVALID_INPUT(agreeTerms, 필수 문구)다")
  void termsEmptyString() throws Exception {
    expectInvalid(body("agreeTerms", ""), "agreeTerms", REQUIRED);
  }

  @Test
  @DisplayName("[MEM-10] agreeTerms가 null이면 400 INVALID_INPUT(agreeTerms, 필수 문구)다")
  void termsNull() throws Exception {
    expectInvalid(body("agreeTerms", null), "agreeTerms", REQUIRED);
  }

  @Test
  @DisplayName("[MEM-10] 두 동의가 모두 false면 fieldErrors에 agreeTerms와 agreePrivacy가 한 번씩 있다")
  void bothNotAgreed() throws Exception {
    Map<String, Object> body = body("agreeTerms", false);
    body.put("agreePrivacy", false);

    signup(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(
            jsonPath("$.fieldErrors[*].field")
                .value(containsInAnyOrder("agreeTerms", "agreePrivacy")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message")
                .value(containsInAnyOrder(TERMS_MESSAGE, PRIVACY_MESSAGE)));
  }

  @Test
  @DisplayName("[MEM-01] 한 IP가 오늘 한도만큼 가입했으면 그 IP의 다음 가입은 429 SIGNUP_LIMIT이고 회원이 생기지 않는다")
  void signupOverIpDailyLimitIsRejected() throws Exception {
    fillSignupLimit("203.0.113.10", signupLimit.dailyPerIp());

    signupFrom("203.0.113.10", body())
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("SIGNUP_LIMIT"));

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member", Integer.class)).isZero();
  }

  @Test
  @DisplayName("[MEM-01] 한도에 한 자리 남은 IP가 이메일 중복으로 가입에 실패하면 자리를 쓰지 않아 다음 가입이 201이다")
  void failedSignupDoesNotUseIpLimit() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "taken@farm.com", "USER", "ACTIVE");
    fillSignupLimit("203.0.113.11", signupLimit.dailyPerIp() - 1);

    signupFrom("203.0.113.11", body("email", "taken@farm.com")).andExpect(status().isConflict());

    signupFrom("203.0.113.11", body()).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[MEM-01] 한 IP가 한도를 채워도 다른 IP의 가입은 201이다")
  void otherIpIsNotLimited() throws Exception {
    fillSignupLimit("203.0.113.12", signupLimit.dailyPerIp());

    signupFrom("203.0.113.13", body()).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[MEM-01] X-Forwarded-For가 없으면 연결 주소로 세어, 한도를 채운 주소의 가입은 429 SIGNUP_LIMIT이다")
  void signupWithoutForwardedHeaderUsesRemoteAddress() throws Exception {
    fillSignupLimit("198.51.100.20", signupLimit.dailyPerIp());

    mockMvc
        .perform(
            withToken(post("/api/auth/signup"))
                .with(request -> {
                  request.setRemoteAddr("198.51.100.20");
                  return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonMapper.shared().writeValueAsString(body())))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("SIGNUP_LIMIT"));
  }

  private void fillSignupLimit(String ip, int count) {
    for (int i = 0; i < count; i++) {
      signupLimiter.acquire(ip);
    }
  }

  private ResultActions signupFrom(String ip, Map<String, Object> body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/signup"))
            .header("X-Forwarded-For", ip)
            .contentType(MediaType.APPLICATION_JSON)
            .content(JsonMapper.shared().writeValueAsString(body)));
  }

  private static Map<String, Object> body() {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("email", EMAIL);
    body.put("password", PASSWORD);
    body.put("name", "김농부");
    body.put("phone", "010-1234-5678");
    body.put("agreeTerms", true);
    body.put("agreePrivacy", true);
    return body;
  }

  private static Map<String, Object> body(String field, Object value) {
    Map<String, Object> body = body();
    body.put(field, value);
    return body;
  }

  private static Map<String, Object> bodyWithout(String field) {
    Map<String, Object> body = body();
    body.remove(field);
    return body;
  }

  private ResultActions signup(Map<String, Object> body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/signup"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(JsonMapper.shared().writeValueAsString(body)));
  }

  private void expectInvalid(Map<String, Object> body, String field, String message)
      throws Exception {
    signup(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(containsInAnyOrder(field)))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));
  }

  private <T> T column(String name, Class<T> type) {
    return jdbc.queryForObject("SELECT " + name + " FROM member", type);
  }
}
