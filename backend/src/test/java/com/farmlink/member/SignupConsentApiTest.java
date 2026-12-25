package com.farmlink.member;

import static com.farmlink.common.privacy.PersonalDataMasker.maskEmail;
import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDateTime;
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
import tools.jackson.databind.json.JsonMapper;

@Transactional
class SignupConsentApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:04:05Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 4, 5);
  private static final String NOW_JSON = "2031-04-01T12:04:05+09:00";
  private static final String EMAIL = "kim@farm.com";
  private static final String SIGNUP_PASSWORD = "farm5678";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("admin@farm.com", PASSWORD);
  }

  @Test
  @DisplayName("[MEM-10] 두 동의가 true인 가입은 201이고 terms_agreed_at·privacy_agreed_at이 가입 시각이다")
  void signupRecordsConsentTimes() throws Exception {
    long id = signup();

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT terms_agreed_at, privacy_agreed_at, created_at FROM member WHERE id = ?", id);
    assertThat(row.get("created_at")).isEqualTo(NOW_KST);
    assertThat(row.get("terms_agreed_at")).isEqualTo(NOW_KST);
    assertThat(row.get("privacy_agreed_at")).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[MEM-10] 가입한 회원의 관리자 회원 상세는 termsAgreedAt·privacyAgreedAt이 가입 시각이다")
  void adminDetailShowsConsentTimes() throws Exception {
    long id = signup();

    detail(id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.termsAgreedAt").value(NOW_JSON))
        .andExpect(jsonPath("$.privacyAgreedAt").value(NOW_JSON));
  }

  @Test
  @DisplayName("[MEM-10] 가입한 회원의 관리자 회원 목록 항목은 termsAgreedAt·privacyAgreedAt이 가입 시각이다")
  void adminListShowsConsentTimes() throws Exception {
    signup();

    mockMvc
        .perform(get("/api/admin/members").param("keyword", EMAIL).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].email").value(maskEmail(EMAIL)))
        .andExpect(jsonPath("$.content[0].termsAgreedAt").value(NOW_JSON))
        .andExpect(jsonPath("$.content[0].privacyAgreedAt").value(NOW_JSON));
  }

  @Test
  @DisplayName("[MEM-10] 가입한 회원이 탈퇴해도 두 동의 시각이 남아 있다")
  void consentTimesSurviveWithdrawal() throws Exception {
    long id = signup();
    MockHttpSession member = login(EMAIL, SIGNUP_PASSWORD);

    mockMvc
        .perform(
            withToken(delete("/api/members/me"))
                .session(member)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\"}".formatted(SIGNUP_PASSWORD)))
        .andExpect(status().isNoContent());

    detail(id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("WITHDRAWN"))
        .andExpect(jsonPath("$.termsAgreedAt").value(NOW_JSON))
        .andExpect(jsonPath("$.privacyAgreedAt").value(NOW_JSON));
  }

  @Test
  @DisplayName("[MEM-10] 관리자가 등록한 회원은 동의 필드를 보내도 관리자 회원 상세의 termsAgreedAt·privacyAgreedAt이 null이다")
  void adminCreatedMemberHasNoConsent() throws Exception {
    String body =
        JsonMapper.shared()
            .writeValueAsString(
                Map.of(
                    "email", "new@farm.com",
                    "password", "farm5678",
                    "name", "박농부",
                    "phone", "010-1111-2222",
                    "memberType", "USER",
                    "reason", "오프라인 신청서로 접수한 회원",
                    "agreeTerms", true,
                    "agreePrivacy", true));
    String created =
        mockMvc
            .perform(
                withToken(post("/api/admin/members"))
                    .session(admin)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    long id = ((Number) JsonPath.read(created, "$.id")).longValue();

    detail(id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.termsAgreedAt").value(nullValue()))
        .andExpect(jsonPath("$.privacyAgreedAt").value(nullValue()));
  }

  private long signup() throws Exception {
    String body =
        JsonMapper.shared()
            .writeValueAsString(
                Map.of(
                    "email",
                    EMAIL,
                    "password",
                    SIGNUP_PASSWORD,
                    "name",
                    "김농부",
                    "phone",
                    "010-1234-5678",
                    "agreeTerms",
                    true,
                    "agreePrivacy",
                    true));
    String response =
        mockMvc
            .perform(
                withToken(post("/api/auth/signup"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return ((Number) JsonPath.read(response, "$.id")).longValue();
  }

  private ResultActions detail(long id) throws Exception {
    return mockMvc.perform(sameOrigin(get("/api/admin/members/{id}", id)).session(admin));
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
