package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.security.LoginMember;
import com.farmlink.member.domain.Totp;
import com.farmlink.member.domain.TotpCodes;
import com.farmlink.member.service.OtpSecretCipher;
import com.farmlink.member.service.PasswordAttemptLimiter;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

class AdminOtpApiTest extends IntegrationTestBase {

  private static final String ADMIN_EMAIL = "otp-admin@farm.com";
  private static final String USER_EMAIL = "otp-user@farm.com";
  private static final String RECOVERY_SQL =
      "UPDATE member SET otp_secret = NULL, otp_pending_secret = NULL, otp_last_step = NULL,"
          + " credential_version = credential_version + 1, updated_at = NOW()"
          + " WHERE email = ? AND member_type = 'ADMIN'";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PasswordAttemptLimiter attemptLimiter;
  @Autowired OtpSecretCipher secretCipher;
  @Autowired Clock clock;

  private final JsonMapper json = JsonMapper.builder().build();
  private long adminId;
  private long userId;

  @BeforeEach
  void setUp() {
    adminId = MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, passwordEncoder, USER_EMAIL, "USER", "ACTIVE");
  }

  @AfterEach
  void cleanUp() {
    attemptLimiter.clear(ADMIN_EMAIL, adminId);
    attemptLimiter.clear(USER_EMAIL, userId);
    jdbc.update("DELETE FROM admin_access_log WHERE admin_id = ?", adminId);
    jdbc.update("DELETE FROM member WHERE id IN (?, ?)", adminId, userId);
  }

  @Test
  @DisplayName(
      "[MEM-13] 관리자가 인증 앱을 등록하면 로그인에 인증번호가 필요하고, 없으면 401 OTP_REQUIRED, 틀리면 401 OTP_INVALID, 맞으면 200이며 같은 번호는 다시 쓸 수 없다")
  void registerThenLoginWithOtp() throws Exception {
    MockHttpSession admin =
        sessionOf(
            login(ADMIN_EMAIL, PASSWORD, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.otpSetupRequired").value(false)));

    String abandoned = begin(admin);
    String secret = begin(admin);
    assertThat(secret).isNotEqualTo(abandoned);
    byte[] pending =
        secretCipher.decrypt(
            jdbc.queryForObject(
                "SELECT otp_pending_secret FROM member WHERE id = ?", byte[].class, adminId));
    assertThat(Totp.base32(pending)).isEqualTo(secret);
    assertThat(storedAsText("otp_pending_secret")).startsWith("v1:");

    confirm(admin, TotpCodes.wrong(pending, now()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("code"))
        .andExpect(
            jsonPath("$.fieldErrors[0].message").value("인증번호가 맞지 않습니다. 인증 앱의 현재 번호를 입력하세요."));
    confirm(admin, TotpCodes.at(pending, now())).andExpect(status().isNoContent());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT otp_secret, otp_pending_secret, otp_last_step FROM member WHERE id = ?",
            adminId);
    assertThat(secretCipher.decrypt((byte[]) row.get("otp_secret"))).isEqualTo(pending);
    assertThat(storedAsText("otp_secret")).startsWith("v1:");
    assertThat(row.get("otp_pending_secret")).isNull();
    assertThat(row.get("otp_last_step")).isNotNull();
    expectInvalidState(withToken(post("/api/admin/otp")).session(admin));
    expectInvalidState(confirmRequest(admin, TotpCodes.at(pending, now())));

    MvcResult required =
        login(ADMIN_EMAIL, PASSWORD, null)
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("OTP_REQUIRED"))
            .andReturn();
    assertThat(securityContextOf(required)).isNull();
    login(ADMIN_EMAIL, PASSWORD, TotpCodes.wrong(pending, now()))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("OTP_INVALID"));
    login(ADMIN_EMAIL, "wrong1234", TotpCodes.at(pending, now() + 30))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

    String next = TotpCodes.at(pending, now() + 30);
    login(ADMIN_EMAIL, PASSWORD, next).andExpect(status().isOk());
    login(ADMIN_EMAIL, PASSWORD, next)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("OTP_INVALID"));
  }

  @Test
  @DisplayName("[MEM-13] 암호화하기 전에 등록한 관리자도 로그인되고, 그 로그인이 비밀값을 v1: 암호문으로 바꾸며 다음 번호로 다시 로그인된다")
  void plainSecretIsEncryptedOnLogin() throws Exception {
    byte[] secret = Totp.newSecret();
    jdbc.update("UPDATE member SET otp_secret = ? WHERE id = ?", secret, adminId);

    login(ADMIN_EMAIL, PASSWORD, TotpCodes.at(secret, now())).andExpect(status().isOk());

    assertThat(storedAsText("otp_secret")).startsWith("v1:");
    login(ADMIN_EMAIL, PASSWORD, TotpCodes.at(secret, now() + 30)).andExpect(status().isOk());
  }

  @Test
  @DisplayName(
      "[MEM-13] 인증 앱 등록이 필요한 세션은 관리자 API와 Swagger, 비밀번호 변경이 403 OTP_SETUP_REQUIRED이고, 내 정보·CSRF·등록만 쓸 수 있으며 등록하면 같은 세션으로 관리자 API를 쓴다")
  void setupRequiredSessionIsRestricted() throws Exception {
    MockHttpSession admin =
        sessionOf(login(ADMIN_EMAIL, PASSWORD, null).andExpect(status().isOk()));
    restrict(admin, false);

    expectOtpSetupRequired(get("/api/admin/members").session(admin));
    expectOtpSetupRequired(get("/v3/api-docs").session(admin));
    expectOtpSetupRequired(
        withToken(patch("/api/members/me/password"))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"currentPassword\":\"%s\",\"newPassword\":\"newfarm1234\"}"
                    .formatted(PASSWORD)));
    mockMvc.perform(get("/api/members/me").session(admin)).andExpect(status().isOk());
    mockMvc.perform(get("/api/auth/csrf").session(admin)).andExpect(status().isOk());

    begin(admin);
    byte[] pending =
        secretCipher.decrypt(
            jdbc.queryForObject(
                "SELECT otp_pending_secret FROM member WHERE id = ?", byte[].class, adminId));
    confirm(admin, TotpCodes.at(pending, now())).andExpect(status().isNoContent());

    mockMvc.perform(get("/api/admin/members").session(admin)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-13] 인증 앱 등록이 필요한 세션도 로그아웃은 204다")
  void setupRequiredSessionCanLogout() throws Exception {
    MockHttpSession admin =
        sessionOf(login(ADMIN_EMAIL, PASSWORD, null).andExpect(status().isOk()));
    restrict(admin, false);

    mockMvc
        .perform(withToken(post("/api/auth/logout")).session(admin))
        .andExpect(status().isNoContent());
    assertThat(admin.isInvalid()).isTrue();
  }

  @Test
  @DisplayName(
      "[MEM-13] 비밀번호 변경과 인증 앱 등록이 모두 필요한 세션은 비밀번호 변경이 먼저라 등록 시작이 403 PASSWORD_CHANGE_REQUIRED다")
  void passwordChangeComesFirst() throws Exception {
    MockHttpSession admin =
        sessionOf(login(ADMIN_EMAIL, PASSWORD, null).andExpect(status().isOk()));
    restrict(admin, true);

    mockMvc
        .perform(withToken(post("/api/admin/otp")).session(admin))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
  }

  @Test
  @DisplayName("[MEM-13] 배포 문서의 복구 SQL을 실행하면 그 관리자의 기존 세션은 401이고 다음 로그인은 인증번호 없이 된다")
  void recoverySqlClearsRegistration() throws Exception {
    byte[] secret = Totp.newSecret();
    jdbc.update("UPDATE member SET otp_secret = ? WHERE id = ?", secret, adminId);
    MockHttpSession admin =
        sessionOf(
            login(ADMIN_EMAIL, PASSWORD, TotpCodes.at(secret, now())).andExpect(status().isOk()));

    assertThat(jdbc.update(RECOVERY_SQL, ADMIN_EMAIL)).isEqualTo(1);

    mockMvc
        .perform(get("/api/members/me").session(admin))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    login(ADMIN_EMAIL, PASSWORD, null).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-13] 일반회원이 인증 앱 등록을 부르면 403 FORBIDDEN이다")
  void userCannotRegister() throws Exception {
    MockHttpSession user = sessionOf(login(USER_EMAIL, PASSWORD, null).andExpect(status().isOk()));

    mockMvc
        .perform(withToken(post("/api/admin/otp")).session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[MEM-13] 로그인의 otp가 숫자 6자리가 아니면 400 INVALID_INPUT(field otp)이다")
  void loginRejectsMalformedOtp() throws Exception {
    login(ADMIN_EMAIL, PASSWORD, "12a456")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("otp"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("인증번호는 숫자 6자리입니다."));
  }

  @Test
  @DisplayName("[MEM-13] 등록 확인의 code가 빈 문자열이면 400 INVALID_INPUT이고 field code 오류는 필수 문구 하나뿐이다")
  void confirmRejectsEmptyCodeOnce() throws Exception {
    MockHttpSession admin =
        sessionOf(login(ADMIN_EMAIL, PASSWORD, null).andExpect(status().isOk()));
    begin(admin);

    confirm(admin, "")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("code"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("필수 항목입니다. 값을 입력하거나 고르세요."));
  }

  private String storedAsText(String column) {
    byte[] stored =
        jdbc.queryForObject(
            "SELECT " + column + " FROM member WHERE id = ?", byte[].class, adminId);
    return new String(stored, StandardCharsets.US_ASCII);
  }

  private long now() {
    return clock.instant().getEpochSecond();
  }

  private String begin(MockHttpSession session) throws Exception {
    String body =
        mockMvc
            .perform(withToken(post("/api/admin/otp")).session(session))
            .andExpect(status().isOk())
            .andExpect(
                jsonPath("$.otpauthUri")
                    .value(startsWith("otpauth://totp/farmlink:otp-admin%40farm.com?secret=")))
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(body).get("secret").asString();
  }

  private ResultActions confirm(MockHttpSession session, String code) throws Exception {
    return mockMvc.perform(confirmRequest(session, code));
  }

  private MockHttpServletRequestBuilder confirmRequest(MockHttpSession session, String code) {
    return withToken(post("/api/admin/otp/confirm"))
        .session(session)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"code\":\"%s\"}".formatted(code));
  }

  private void expectInvalidState(MockHttpServletRequestBuilder request) throws Exception {
    mockMvc
        .perform(request)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
  }

  private void expectOtpSetupRequired(MockHttpServletRequestBuilder request) throws Exception {
    mockMvc
        .perform(request)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("OTP_SETUP_REQUIRED"));
  }

  private void restrict(MockHttpSession session, boolean passwordChangeRequired) {
    SecurityContext context =
        (SecurityContext)
            session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
    LoginMember login = (LoginMember) context.getAuthentication().getPrincipal();
    context.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            new LoginMember(
                login.id(),
                login.memberType(),
                login.credentialVersion(),
                passwordChangeRequired,
                true),
            null,
            context.getAuthentication().getAuthorities()));
  }

  private ResultActions login(String email, String password, String otp) throws Exception {
    String otpField = otp == null ? "" : ",\"otp\":\"%s\"".formatted(otp);
    return mockMvc.perform(
        withToken(post("/api/auth/login"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"email\":\"%s\",\"password\":\"%s\"%s}".formatted(email, password, otpField)));
  }

  private static Object securityContextOf(MvcResult result) {
    HttpSession session = result.getRequest().getSession(false);
    return session == null
        ? null
        : session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
  }

  private static MockHttpSession sessionOf(ResultActions login) {
    return (MockHttpSession) login.andReturn().getRequest().getSession(false);
  }
}
