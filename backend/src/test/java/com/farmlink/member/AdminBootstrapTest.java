package com.farmlink.member;

import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.AdminBootstrap;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import jakarta.validation.Validator;
import java.time.Clock;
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
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class AdminBootstrapTest extends IntegrationTestBase {

  private static final String PASSWORD = "admin1234";

  @Autowired JdbcTemplate jdbc;
  @Autowired MemberMapper mapper;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired Validator validator;
  @Autowired Clock clock;
  @Autowired MockMvc mockMvc;
  @Autowired JsonMapper jsonMapper;

  @BeforeEach
  void clearAdmins() {
    jdbc.update("DELETE FROM member WHERE member_type = 'ADMIN'");
  }

  @Test
  @DisplayName("ADMIN 없음과 두 환경 변수로 실행하면 ADMIN·ACTIVE·grade_code NULL 회원 1명이 BCrypt 비밀번호로 생긴다")
  void createsAdmin() {
    run("admin@farm.com", PASSWORD);

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT member_type, status, grade_code, password FROM member WHERE member_type ="
                + " 'ADMIN'");
    assertThat(row.get("member_type")).isEqualTo("ADMIN");
    assertThat(row.get("status")).isEqualTo("ACTIVE");
    assertThat(row.get("grade_code")).isNull();
    assertThat(row.get("password").toString()).startsWith("$2");
    assertThat(passwordEncoder.matches(PASSWORD, row.get("password").toString())).isTrue();
    assertThat(adminCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("Runner가 만든 관리자는 그 이메일·비밀번호로 로그인하면 200이고 memberType이 ADMIN이다")
  void adminCanLogin() throws Exception {
    run("admin@farm.com", PASSWORD);

    mockMvc
        .perform(
            withToken(post("/api/auth/login"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    jsonMapper.writeValueAsString(
                        Map.of("email", "admin@farm.com", "password", PASSWORD))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.memberType").value("ADMIN"));
  }

  @Test
  @DisplayName("ADMIN이 이미 있으면 다른 이메일 환경 변수로 실행해도 ADMIN 수가 그대로다")
  void existingAdminKept() {
    MemberFixture.insert(jdbc, passwordEncoder, "first@farm.com", "ADMIN", "ACTIVE");

    run("other@farm.com", PASSWORD);

    assertThat(adminCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("Runner를 두 번 실행해도 ADMIN 수는 1이다")
  void idempotent() {
    run("admin@farm.com", PASSWORD);
    run("admin@farm.com", PASSWORD);

    assertThat(adminCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("앞뒤 공백과 대문자가 있는 ADMIN_EMAIL은 정규화한 email로 저장된다")
  void emailNormalized() {
    run(" Admin@Farm.com ", PASSWORD);

    assertThat(
            jdbc.queryForObject(
                "SELECT email FROM member WHERE member_type = 'ADMIN'", String.class))
        .isEqualTo("admin@farm.com");
  }

  @Test
  @DisplayName("만든 관리자의 name은 '관리자'이고 phone·region_code가 NULL이며 member_history 행이 없다")
  void nameAndNoHistory() {
    run("admin@farm.com", PASSWORD);

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT id, name, phone, region_code FROM member WHERE member_type = 'ADMIN'");
    assertThat(row.get("name")).isEqualTo("관리자");
    assertThat(row.get("phone")).isNull();
    assertThat(row.get("region_code")).isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_history WHERE member_id = ?",
                Long.class,
                row.get("id")))
        .isZero();
  }

  @Test
  @DisplayName("같은 email(대소문자만 다름)의 USER가 있으면 회원 수·memberType·password가 그대로고 예외가 없다")
  void sameEmailUserKept() {
    MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "USER", "ACTIVE");
    long before = memberCount();
    String passwordBefore =
        jdbc.queryForObject(
            "SELECT password FROM member WHERE email = 'admin@farm.com'", String.class);

    run("ADMIN@Farm.com", PASSWORD);

    assertThat(memberCount()).isEqualTo(before);
    Map<String, Object> row =
        jdbc.queryForMap("SELECT member_type, password FROM member WHERE email = 'admin@farm.com'");
    assertThat(row.get("member_type")).isEqualTo("USER");
    assertThat(row.get("password")).isEqualTo(passwordBefore);
  }

  @Test
  @DisplayName("[MEM-10] 부트스트랩 관리자의 관리자 회원 상세는 termsAgreedAt·privacyAgreedAt이 null이다")
  void bootstrapAdminHasNoConsent() throws Exception {
    run("admin@farm.com", PASSWORD);
    Long id = jdbc.queryForObject("SELECT id FROM member WHERE member_type = 'ADMIN'", Long.class);
    MockHttpSession session =
        (MockHttpSession)
            mockMvc
                .perform(
                    withToken(post("/api/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            jsonMapper.writeValueAsString(
                                Map.of("email", "admin@farm.com", "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn()
                .getRequest()
                .getSession(false);

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", id)).session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.termsAgreedAt").value(nullValue()))
        .andExpect(jsonPath("$.privacyAgreedAt").value(nullValue()));
  }

  @Test
  @DisplayName(
      "비밀번호 변경을 강제하는 설정으로 만든 관리자는 첫 로그인에서 passwordChangeRequired가 true이고 관리자 API가 403 PASSWORD_CHANGE_REQUIRED이며 비밀번호를 바꾸면 200이다")
  void forcedAdminMustChangePassword() throws Exception {
    run("admin@farm.com", PASSWORD, true);

    MockHttpSession session = login(true);
    mockMvc
        .perform(get("/api/admin/members").session(session))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
    mockMvc
        .perform(get("/v3/api-docs").session(session))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

    mockMvc
        .perform(
            withToken(patch("/api/members/me/password"))
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    jsonMapper.writeValueAsString(
                        Map.of("currentPassword", PASSWORD, "newPassword", "admin5678"))))
        .andExpect(status().isNoContent());
    mockMvc.perform(get("/api/admin/members").session(session)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("비밀번호 변경을 강제하지 않는 설정으로 만든 관리자는 첫 로그인부터 관리자 API가 200이다")
  void unforcedAdminUsesAdminApi() throws Exception {
    run("admin@farm.com", PASSWORD, false);

    MockHttpSession session = login(false);
    mockMvc.perform(get("/api/admin/members").session(session)).andExpect(status().isOk());
  }

  private MockHttpSession login(boolean passwordChangeRequired) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        jsonMapper.writeValueAsString(
                            Map.of("email", "admin@farm.com", "password", PASSWORD))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.passwordChangeRequired").value(passwordChangeRequired))
            .andReturn()
            .getRequest()
            .getSession(false);
  }

  private void run(String email, String password) {
    run(email, password, false);
  }

  private void run(String email, String password, boolean forcePasswordChange) {
    new AdminBootstrap(
            mapper,
            passwordEncoder,
            validator,
            new AdminProperties(email, password, false, forcePasswordChange),
            clock)
        .run(null);
  }

  private long adminCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM member WHERE member_type = 'ADMIN'", Long.class);
  }

  private long memberCount() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM member", Long.class);
  }
}
