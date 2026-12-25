package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.service.PasswordAttemptLimiter;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.PasswordAttempts;
import org.junit.jupiter.api.AfterEach;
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

class PasswordChangeLockApiTest extends IntegrationTestBase {

  private static final String EMAIL = "pwlock@farm.com";
  private static final String IP = "10.2.0.1";
  private static final String OTHER_IP = "10.2.0.2";
  private static final String WRONG = "wrong1234";
  private static final String NEW_PASSWORD = "newfarm5678";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PasswordAttemptLimiter attemptLimiter;

  private long memberId;
  private MockHttpSession session;

  @BeforeEach
  void setUp() throws Exception {
    memberId = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    session =
        (MockHttpSession)
            mockMvc
                .perform(
                    withToken(post("/api/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn()
                .getRequest()
                .getSession(false);
  }

  @AfterEach
  void cleanUp() {
    jdbc.update(
        "DELETE d FROM job_post_date d JOIN job_post j ON j.id = d.job_post_id WHERE j.poster_id = ?",
        memberId);
    jdbc.update("DELETE FROM job_post WHERE poster_id = ?", memberId);
    jdbc.update("DELETE FROM member WHERE id = ?", memberId);
    attemptLimiter.clear(EMAIL, memberId);
  }

  @Test
  @DisplayName(
      "[MEM-03] 한 IP에서 현재 비밀번호를 설정값 횟수만큼 틀린 뒤 맞는 현재 비밀번호로 바꾸면 423 PASSWORD_LOCKED이고 비밀번호가 바뀌지 않는다")
  void lockedAfterFailures() throws Exception {
    failTimes(IP, PasswordAttempts.MAX_FAILURES);
    String before = passwordHash();

    change(PASSWORD, IP)
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.code").value("PASSWORD_LOCKED"));

    assertThat(passwordHash()).isEqualTo(before);
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호 변경이 잠긴 동안 틀린 현재 비밀번호를 보내도 400이 아니라 423 PASSWORD_LOCKED다")
  void lockedWrongPassword() throws Exception {
    failTimes(IP, PasswordAttempts.MAX_FAILURES);

    change(WRONG, IP)
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.code").value("PASSWORD_LOCKED"));
  }

  @Test
  @DisplayName("[MEM-03] 다른 IP에서 현재 비밀번호를 설정값 횟수만큼 틀려도 이 IP에서는 비밀번호를 바꿀 수 있다")
  void otherIpFailuresDoNotLock() throws Exception {
    failTimes(OTHER_IP, PasswordAttempts.MAX_FAILURES);

    change(PASSWORD, IP).andExpect(status().isNoContent());
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호 변경에 성공하면 그 IP의 현재 비밀번호 실패 횟수를 0부터 다시 센다")
  void successResetsFailures() throws Exception {
    failTimes(IP, PasswordAttempts.MAX_FAILURES - 1);
    change(PASSWORD, IP).andExpect(status().isNoContent());
    failTimes(IP, 1);

    change(NEW_PASSWORD, "another1234", IP).andExpect(status().isNoContent());
  }

  @Test
  @DisplayName(
      "[MEM-04] 한 IP에서 탈퇴 비밀번호를 설정값 횟수만큼 틀린 뒤 맞는 비밀번호로 탈퇴하면 423 PASSWORD_LOCKED이고 회원은 ACTIVE다")
  void withdrawLockedAfterFailures() throws Exception {
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      withdraw(WRONG, IP).andExpect(status().isBadRequest());
    }

    withdraw(PASSWORD, IP)
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.code").value("PASSWORD_LOCKED"));
    withdraw(WRONG, IP).andExpect(status().isLocked());

    assertThat(memberStatus()).isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName(
      "[MEM-04] 설정값 횟수만큼 틀린 뒤에는 탈퇴 조건에 걸리는 회원도 맞는 비밀번호에 409 WITHDRAW_BLOCKED가 아니라 423 PASSWORD_LOCKED를 받는다")
  void lockCheckedBeforeWithdrawConditions() throws Exception {
    JobFixture.insert(jdbc, memberId, "OPEN");
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      withdraw(WRONG, IP).andExpect(status().isBadRequest());
    }

    withdraw(PASSWORD, IP)
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.code").value("PASSWORD_LOCKED"));
  }

  @Test
  @DisplayName("[MEM-04] 탈퇴 비밀번호가 맞으면 탈퇴 조건에 걸려 409여도 그 IP의 실패 횟수를 0부터 다시 센다")
  void matchedWithdrawPasswordResetsFailures() throws Exception {
    JobFixture.insert(jdbc, memberId, "OPEN");
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES - 1; i++) {
      withdraw(WRONG, IP).andExpect(status().isBadRequest());
    }
    withdraw(PASSWORD, IP)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("WITHDRAW_BLOCKED"));

    for (int i = 0; i < PasswordAttempts.MAX_FAILURES - 1; i++) {
      withdraw(WRONG, IP).andExpect(status().isBadRequest());
    }
    withdraw(PASSWORD, IP).andExpect(status().isConflict());
  }

  @Test
  @DisplayName("[MEM-04] 비밀번호 변경과 탈퇴의 현재 비밀번호 실패는 같은 회원과 IP에서 함께 세어, 번갈아 틀려도 설정값 횟수에서 둘 다 잠긴다")
  void changeAndWithdrawShareFailures() throws Exception {
    failTimes(IP, PasswordAttempts.MAX_FAILURES - 1);
    withdraw(WRONG, IP).andExpect(status().isBadRequest());

    change(PASSWORD, IP).andExpect(status().isLocked());
    withdraw(PASSWORD, IP).andExpect(status().isLocked());
    assertThat(memberStatus()).isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("[MEM-04] 다른 IP에서 탈퇴 비밀번호를 설정값 횟수만큼 틀려도 이 IP에서는 탈퇴할 수 있다")
  void otherIpWithdrawFailuresDoNotLock() throws Exception {
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      withdraw(WRONG, OTHER_IP).andExpect(status().isBadRequest());
    }

    withdraw(PASSWORD, IP).andExpect(status().isNoContent());
    assertThat(memberStatus()).isEqualTo("WITHDRAWN");
  }

  private ResultActions withdraw(String password, String ip) throws Exception {
    return mockMvc.perform(
        withToken(delete("/api/members/me"))
            .session(session)
            .header("X-Forwarded-For", ip)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"%s\"}".formatted(password)));
  }

  private String memberStatus() {
    return jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, memberId);
  }

  private void failTimes(String ip, int times) throws Exception {
    for (int i = 0; i < times; i++) {
      change(WRONG, ip).andExpect(status().isBadRequest());
    }
  }

  private ResultActions change(String current, String ip) throws Exception {
    return change(current, NEW_PASSWORD, ip);
  }

  private ResultActions change(String current, String next, String ip) throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/members/me/password"))
            .session(session)
            .header("X-Forwarded-For", ip)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next)));
  }

  private String passwordHash() {
    return jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, memberId);
  }
}
