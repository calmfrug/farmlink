package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationAcceptCheckinCodeTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName("[APP-04] 작업일 3개 공고를 수락하면 work_schedule 3행마다 checkin_code가 숫자 6자리이고 실패 횟수는 0이다")
  void everyScheduleGetsCheckinCode() throws Exception {
    doReturn(NOW).when(clock).instant();
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(today.plusDays(3), today.plusDays(4), today.plusDays(5)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(withToken(post("/api/applications/{id}/accept", applicationId)).session(login()))
        .andExpect(status().isOk());

    List<String> codes =
        jdbc.queryForList(
            "SELECT checkin_code FROM work_schedule WHERE application_id = ?",
            String.class,
            applicationId);
    assertThat(codes).hasSize(3).allMatch(code -> code.matches("\\d{6}"));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?"
                    + " AND checkin_fail_count = 0",
                Integer.class,
                applicationId))
        .isEqualTo(3);
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"poster@farm.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
