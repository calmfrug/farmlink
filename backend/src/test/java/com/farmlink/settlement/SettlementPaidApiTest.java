package com.farmlink.settlement;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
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

@Transactional
class SettlementPaidApiTest extends SpyBeansIntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private long strangerId;
  private long adminId;
  private int sequence;

  @BeforeEach
  void setUp() {
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    strangerId = MemberFixture.insert(jdbc, encoder, "stranger@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName("[PAY-02] UNPAID 정산을 구인자가 지급 완료로 표시하면 200 PAID이고 paidAt이 기록된다")
  void posterMarksPaid() throws Exception {
    long id = settlement(posterId, workerId, "UNPAID");

    mockMvc
        .perform(paid(id, "poster@farm.com"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.status").value("PAID"))
        .andExpect(jsonPath("$.paidAt").isNotEmpty());

    assertThat(jdbc.queryForObject("SELECT paid_at FROM settlement WHERE id = ?", Object.class, id))
        .isNotNull();
  }

  @Test
  @DisplayName("[PAY-02] PAID 정산을 다시 표시하면 409 INVALID_STATE이고 paid_at이 바뀌지 않는다")
  void alreadyPaid() throws Exception {
    long id = settlement(posterId, workerId, "PAID");
    Object before =
        jdbc.queryForObject("SELECT paid_at FROM settlement WHERE id = ?", Object.class, id);

    mockMvc
        .perform(paid(id, "poster@farm.com"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(jdbc.queryForObject("SELECT paid_at FROM settlement WHERE id = ?", Object.class, id))
        .isEqualTo(before);
  }

  @Test
  @DisplayName("[PAY-02] 정산의 작업자가 지급 완료를 표시하면 403 FORBIDDEN이고 UNPAID로 남는다")
  void workerForbidden() throws Exception {
    long id = settlement(posterId, workerId, "UNPAID");

    mockMvc
        .perform(paid(id, "worker@farm.com"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(id)).isEqualTo("UNPAID");
  }

  @Test
  @DisplayName("[PAY-02] 관계없는 USER가 표시하면 403 FORBIDDEN이고 UNPAID로 남는다")
  void strangerForbidden() throws Exception {
    long id = settlement(posterId, workerId, "UNPAID");

    mockMvc
        .perform(paid(id, "stranger@farm.com"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(id)).isEqualTo("UNPAID");
  }

  @Test
  @DisplayName("[PAY-02] 없는 정산 id를 표시하면 404 NOT_FOUND")
  void notFound() throws Exception {
    mockMvc
        .perform(paid(999999L, "poster@farm.com"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[PAY-02] ADMIN이 지급 완료를 표시하면 403 FORBIDDEN이고 UNPAID로 남는다")
  void adminCannotMarkPaid() throws Exception {
    long id = settlement(posterId, workerId, "UNPAID");

    mockMvc
        .perform(paid(id, "admin@farm.com"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(id)).isEqualTo("UNPAID");
  }

  @Test
  @DisplayName("[PAY-02] ADMIN이 목록을 조회하면 403 FORBIDDEN")
  void adminCannotList() throws Exception {
    mockMvc
        .perform(get("/api/settlements").param("as", "POSTER").session(login("admin@farm.com")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[PAY-02] 내가 구인자인 정산 2건과 작업자인 정산 1건이 있을 때 as=POSTER는 2건만 최신순으로 준다")
  void listAsPoster() throws Exception {
    long older = settlement(posterId, workerId, "UNPAID", LocalDateTime.of(2031, 4, 1, 9, 0));
    long newer = settlement(posterId, strangerId, "UNPAID", LocalDateTime.of(2031, 4, 2, 9, 0));
    settlement(strangerId, posterId, "UNPAID", LocalDateTime.of(2031, 4, 3, 9, 0));

    mockMvc
        .perform(get("/api/settlements").param("as", "POSTER").session(login("poster@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[0].id").value(newer))
        .andExpect(jsonPath("$.content[1].id").value(older))
        .andExpect(jsonPath("$.content[0].poster.id").value(posterId))
        .andExpect(jsonPath("$.content[0].jobTitle").isNotEmpty());
  }

  @Test
  @DisplayName("[PAY-02] 같은 데이터에서 as=WORKER는 내가 작업자인 1건만 준다")
  void listAsWorker() throws Exception {
    settlement(posterId, workerId, "UNPAID", LocalDateTime.of(2031, 4, 1, 9, 0));
    settlement(posterId, strangerId, "UNPAID", LocalDateTime.of(2031, 4, 2, 9, 0));
    long mine = settlement(strangerId, posterId, "UNPAID", LocalDateTime.of(2031, 4, 3, 9, 0));

    mockMvc
        .perform(get("/api/settlements").param("as", "WORKER").session(login("poster@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(mine))
        .andExpect(jsonPath("$.content[0].worker.id").value(posterId));
  }

  @Test
  @DisplayName("[PAY-02] UNPAID와 PAID 정산이 있을 때 as=POSTER&status=PAID는 PAID만 준다")
  void listFilteredByStatus() throws Exception {
    settlement(posterId, workerId, "UNPAID", LocalDateTime.of(2031, 4, 1, 9, 0));
    long paid = settlement(posterId, strangerId, "PAID", LocalDateTime.of(2031, 4, 2, 9, 0));

    mockMvc
        .perform(
            get("/api/settlements")
                .param("as", "POSTER")
                .param("status", "PAID")
                .session(login("poster@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(paid))
        .andExpect(jsonPath("$.content[0].status").value("PAID"));
  }

  @Test
  @DisplayName("[PAY-02] 첫 쪽이 가득 차면 as=POSTER 정산 건수는 구인자와 status 조건을 함께 적용한 수다")
  void listCountAsPosterAppliesPosterAndStatus() throws Exception {
    settlement(posterId, workerId, "UNPAID");
    settlement(posterId, workerId, "UNPAID");
    settlement(posterId, workerId, "PAID");
    settlement(strangerId, posterId, "UNPAID");

    mockMvc
        .perform(
            get("/api/settlements")
                .param("as", "POSTER")
                .param("status", "UNPAID")
                .param("size", "1")
                .session(login("poster@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[PAY-02] 첫 쪽이 가득 차면 as=WORKER 정산 건수는 작업자와 status 조건을 함께 적용한 수다")
  void listCountAsWorkerAppliesWorkerAndStatus() throws Exception {
    settlement(posterId, workerId, "UNPAID");
    settlement(posterId, workerId, "UNPAID");
    settlement(posterId, workerId, "PAID");
    settlement(workerId, strangerId, "UNPAID");

    mockMvc
        .perform(
            get("/api/settlements")
                .param("as", "WORKER")
                .param("status", "UNPAID")
                .param("size", "1")
                .session(login("worker@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[PAY-02] as가 없으면 400 INVALID_INPUT, field as")
  void missingAs() throws Exception {
    mockMvc
        .perform(get("/api/settlements").session(login("poster@farm.com")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("as"))
        .andExpect(jsonPath("$.fieldErrors[0].message").isNotEmpty());
  }

  @Test
  @DisplayName("[PAY-02] as가 허용 밖 값이면 400 INVALID_INPUT, field as")
  void invalidAs() throws Exception {
    mockMvc
        .perform(get("/api/settlements").param("as", "ADMIN").session(login("poster@farm.com")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("as"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("형식이 맞지 않습니다. 값을 확인하세요."));
  }

  @Test
  @DisplayName("[PAY-02] 작업자가 탈퇴회원으로 비식별된 정산을 구인자가 조회하면 worker.name이 탈퇴회원이다")
  void withdrawnWorkerName() throws Exception {
    long id = settlement(posterId, workerId, "UNPAID");
    jdbc.update("UPDATE member SET name = '탈퇴회원', status = 'WITHDRAWN' WHERE id = ?", workerId);

    mockMvc
        .perform(get("/api/settlements").param("as", "POSTER").session(login("poster@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(id))
        .andExpect(jsonPath("$.content[0].worker.name").value("탈퇴회원"));
  }

  private long settlement(long poster, long worker, String status) {
    return settlement(poster, worker, status, LocalDateTime.of(2031, 4, 1, 18, 0));
  }

  private long settlement(long poster, long worker, String status, LocalDateTime createdAt) {
    sequence++;
    long jobId =
        JobFixture.insert(
            jdbc,
            poster,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 4, 1).plusDays(sequence)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, worker, "COMPLETED");
    long id = SettlementFixture.insert(jdbc, applicationId, poster, worker, 120000, 1, status);
    jdbc.update("UPDATE settlement SET created_at = ? WHERE id = ?", createdAt, id);
    return id;
  }

  private String statusOf(long id) {
    return jdbc.queryForObject("SELECT status FROM settlement WHERE id = ?", String.class, id);
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder paid(
      long id, String email) throws Exception {
    return withToken(post("/api/settlements/{id}/paid", id)).session(login(email));
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
