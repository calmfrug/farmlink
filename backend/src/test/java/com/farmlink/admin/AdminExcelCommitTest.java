package com.farmlink.admin;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.admin.service.ExcelExportService;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AdminExcelCommitTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired ExcelExportService service;

  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    cleanRows();
    MemberFixture.insert(jdbc, passwordEncoder, "excelcommit-admin@farm.com", "ADMIN", "ACTIVE");
    admin = login();
  }

  @AfterEach
  void cleanUp() {
    cleanRows();
  }

  @Test
  @DisplayName("[PRV-03] 회원 엑셀을 호출하면 200이고 커밋된 MEMBER_EXCEL 접근 기록이 정확히 한 행이다")
  void memberExcelCommitsAccessLog() throws Exception {
    mockMvc
        .perform(sameOrigin(get("/api/admin/members/excel")).session(admin))
        .andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isEqualTo(1);
    Map<String, Object> row = jdbc.queryForMap("SELECT action, admin_id FROM admin_access_log");
    assertThat(row.get("action")).isEqualTo("MEMBER_EXCEL");
    assertThat(((Number) row.get("admin_id")).longValue())
        .isEqualTo(memberId("excelcommit-admin@farm.com"));
  }

  @Test
  @DisplayName("[PRV-03] 정산 엑셀을 호출하면 200이고 커밋된 SETTLEMENT_EXCEL 접근 기록이 정확히 한 행이다")
  void settlementExcelCommitsAccessLog() throws Exception {
    long posterId =
        MemberFixture.insert(
            jdbc, passwordEncoder, "excelcommit-poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(
            jdbc, passwordEncoder, "excelcommit-worker@farm.com", "USER", "ACTIVE");
    long jobId = JobFixture.insert(jdbc, posterId, "COMPLETED");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 2, "UNPAID");

    mockMvc
        .perform(
            sameOrigin(get("/api/admin/settlements/excel"))
                .param("from", "2031-04-01")
                .param("to", "2031-04-02")
                .session(admin))
        .andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isEqualTo(1);
    Map<String, Object> row = jdbc.queryForMap("SELECT action, admin_id FROM admin_access_log");
    assertThat(row.get("action")).isEqualTo("SETTLEMENT_EXCEL");
    assertThat(((Number) row.get("admin_id")).longValue())
        .isEqualTo(memberId("excelcommit-admin@farm.com"));
  }

  @Test
  @DisplayName("[PRV-03] 회원·정산 엑셀은 접근 기록을 커밋하고 트랜잭션을 끝낸 뒤 파일을 쓰며, 쓰다가 실패해도 기록은 남는다")
  void writesFileAfterTransaction() {
    long adminId = memberId("excelcommit-admin@farm.com");
    LocalDate day = LocalDate.of(2031, 4, 1);
    AdminMemberSearchRequest all = new AdminMemberSearchRequest(null, null, null, null, null);

    assertThatThrownBy(() -> service.exportMembers(all, adminId, failingOutput()))
        .hasMessage("transaction=false");
    assertThatThrownBy(() -> service.exportSettlements(day, day, adminId, failingOutput()))
        .hasMessage("transaction=false");

    assertThat(
            jdbc.queryForList(
                "SELECT action FROM admin_access_log WHERE admin_id = ? ORDER BY id",
                String.class,
                adminId))
        .containsExactly("MEMBER_EXCEL", "SETTLEMENT_EXCEL");
  }

  private static OutputStream failingOutput() {
    return new OutputStream() {
      @Override
      public void write(int b) throws IOException {
        throw new IOException(
            "transaction=" + TransactionSynchronizationManager.isActualTransactionActive());
      }
    };
  }

  private void cleanRows() {
    jdbc.update(
        "DELETE FROM admin_access_log WHERE admin_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'excelcommit-%@farm.com')");
    jdbc.update(
        "DELETE FROM settlement WHERE poster_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'excelcommit-%@farm.com')"
            + " OR worker_id IN (SELECT id FROM member WHERE email LIKE 'excelcommit-%@farm.com')");
    jdbc.update(
        "DELETE FROM job_application_date WHERE application_id IN"
            + " (SELECT a.id FROM job_application a JOIN job_post j ON j.id = a.job_post_id"
            + " WHERE j.poster_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'excelcommit-%@farm.com'))");
    jdbc.update(
        "DELETE FROM job_application WHERE job_post_id IN"
            + " (SELECT id FROM job_post WHERE poster_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'excelcommit-%@farm.com'))");
    jdbc.update(
        "DELETE FROM job_post_date WHERE job_post_id IN"
            + " (SELECT id FROM job_post WHERE poster_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'excelcommit-%@farm.com'))");
    jdbc.update(
        "DELETE FROM job_post WHERE poster_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'excelcommit-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'excelcommit-%@farm.com'");
  }

  private long memberId(String email) {
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"excelcommit-admin@farm.com\",\"password\":\"%s\"}"
                            .formatted(PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
