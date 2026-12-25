package com.farmlink.notification;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PushOutboxAdminApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";
  private static final LocalDateTime OLD_SEND_AFTER = LocalDateTime.of(2031, 3, 31, 9, 0);
  private static final LocalDateTime OLD_NEXT_ATTEMPT = LocalDateTime.of(2031, 3, 31, 10, 0);
  private static final LocalDateTime OLD_CREATED = LocalDateTime.of(2031, 3, 30, 8, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired SqlSessionFactory sqlSessionFactory;
  @Autowired DataSource dataSource;

  private long memberId;
  private MockHttpSession admin;
  private MockHttpSession member;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update("DELETE FROM notification");
    memberId =
        MemberFixture.insert(jdbc, encoder, "outbox-admin-member@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "outbox-admin-admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("outbox-admin-admin@farm.com");
    member = login("outbox-admin-member@farm.com");
  }

  @Test
  @DisplayName("[NOT-05] PENDING 둘, SENT 하나, FAILED 하나면 요약은 2, 1, 0, 1이다")
  void summaryCountsEachStatus() throws Exception {
    insertOutbox(
        insertNotification("대기1", "APPLICATION_ACCEPTED"), "APPLICATION_ACCEPTED", "PENDING");
    insertOutbox(
        insertNotification("대기2", "APPLICATION_ACCEPTED"), "APPLICATION_ACCEPTED", "PENDING");
    insertOutbox(insertNotification("완료", "JOB_CANCELED"), "JOB_CANCELED", "SENT");
    insertOutbox(insertNotification("실패", "JOB_CANCELED"), "JOB_CANCELED", "FAILED");

    mockMvc
        .perform(get("/api/admin/push-outbox/summary").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pending").value(2))
        .andExpect(jsonPath("$.sent").value(1))
        .andExpect(jsonPath("$.skipped").value(0))
        .andExpect(jsonPath("$.failed").value(1));
  }

  @Test
  @DisplayName("[NOT-05] 요약은 보낼 차례가 된 시각이 최근 7일 안인 행만 세고 7일 경계의 행은 센다")
  void summaryCountsOnlyRowsDueInLastSevenDays() throws Exception {
    LocalDateTime boundary = LocalDateTime.of(2031, 3, 25, 12, 0);
    for (String status : List.of("PENDING", "SENT", "SKIPPED", "FAILED")) {
      insertOutbox(
          insertNotification("경계 " + status, "JOB_CANCELED"), "JOB_CANCELED", status, boundary);
      insertOutbox(
          insertNotification("지난 " + status, "JOB_CANCELED"),
          "JOB_CANCELED",
          status,
          boundary.minusSeconds(1));
    }

    mockMvc
        .perform(get("/api/admin/push-outbox/summary").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pending").value(1))
        .andExpect(jsonPath("$.sent").value(1))
        .andExpect(jsonPath("$.skipped").value(1))
        .andExpect(jsonPath("$.failed").value(1));
  }

  @Test
  @DisplayName("[NOT-05] 요약은 지난 행이 많아도 최근 7일 안의 행만 읽는다")
  void summaryReadsOnlyRecentRows() throws Exception {
    LocalDateTime recent = LocalDateTime.of(2031, 3, 31, 9, 0);
    LocalDateTime old = LocalDateTime.of(2031, 3, 1, 9, 0);
    for (String status : List.of("PENDING", "SENT", "SKIPPED", "FAILED")) {
      insertOutbox(
          insertNotification("최근 " + status, "JOB_CANCELED"), "JOB_CANCELED", status, recent);
    }
    for (int i = 0; i < 100; i++) {
      insertOutbox(insertNotification("지난 " + i, "JOB_CANCELED"), "JOB_CANCELED", "SENT", old);
    }
    MapperQuery query =
        MapperQuery.of(
            sqlSessionFactory,
            "com.farmlink.notification.mapper.NotificationOutboxMapper.summary",
            Map.of("since", LocalDateTime.of(2031, 3, 25, 12, 0)));

    long rowsRead = query.rowsRead(DataSourceUtils.getConnection(dataSource));

    assertThat(rowsRead)
        .as(() -> query.explain(DataSourceUtils.getConnection(dataSource)).toString())
        .isBetween(1L, 20L);
  }

  @Test
  @DisplayName("[NOT-05] outbox가 없으면 요약 네 값은 모두 0이다")
  void summaryIsZeroWhenEmpty() throws Exception {
    mockMvc
        .perform(get("/api/admin/push-outbox/summary").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pending").value(0))
        .andExpect(jsonPath("$.sent").value(0))
        .andExpect(jsonPath("$.skipped").value(0))
        .andExpect(jsonPath("$.failed").value(0));
  }

  @Test
  @DisplayName("[NOT-05] FAILED 목록은 FAILED 행만 id 내림차순이고 알림이 지워진 행은 message만 null, type은 남는다")
  void failedListIsNewestFirstAndKeepsTypeWithoutNotification() throws Exception {
    long first =
        insertOutbox(
            insertNotification("첫 실패", "APPLICATION_ACCEPTED"), "APPLICATION_ACCEPTED", "FAILED");
    long secondNotification = insertNotification("지워진 알림", "JOB_CANCELED");
    long second = insertOutbox(secondNotification, "JOB_CANCELED", "FAILED");
    jdbc.update("DELETE FROM notification WHERE id = ?", secondNotification);
    insertOutbox(
        insertNotification("대기", "APPLICATION_ACCEPTED"), "APPLICATION_ACCEPTED", "PENDING");
    long third =
        insertOutbox(insertNotification("셋째 실패", "JOB_CANCELED"), "JOB_CANCELED", "FAILED");

    mockMvc
        .perform(get("/api/admin/push-outbox").param("status", "FAILED").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content.length()").value(3))
        .andExpect(jsonPath("$.content[0].id").value(third))
        .andExpect(jsonPath("$.content[0].status").value("FAILED"))
        .andExpect(jsonPath("$.content[1].id").value(second))
        .andExpect(jsonPath("$.content[1].status").value("FAILED"))
        .andExpect(jsonPath("$.content[1].type").value("JOB_CANCELED"))
        .andExpect(jsonPath("$.content[1].message").value(nullValue()))
        .andExpect(jsonPath("$.content[2].id").value(first))
        .andExpect(jsonPath("$.content[2].status").value("FAILED"));
  }

  @Test
  @DisplayName("[NOT-05] status가 없으면 상태와 관계없이 모든 행을 id 내림차순으로 준다")
  void listWithoutStatusReturnsAll() throws Exception {
    long pending =
        insertOutbox(
            insertNotification("대기", "APPLICATION_ACCEPTED"), "APPLICATION_ACCEPTED", "PENDING");
    long sent = insertOutbox(insertNotification("완료", "JOB_CANCELED"), "JOB_CANCELED", "SENT");
    long skipped =
        insertOutbox(insertNotification("건너뜀", "JOB_CANCELED"), "JOB_CANCELED", "SKIPPED");

    mockMvc
        .perform(get("/api/admin/push-outbox").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content[0].id").value(skipped))
        .andExpect(jsonPath("$.content[0].status").value("SKIPPED"))
        .andExpect(jsonPath("$.content[1].id").value(sent))
        .andExpect(jsonPath("$.content[1].status").value("SENT"))
        .andExpect(jsonPath("$.content[2].id").value(pending))
        .andExpect(jsonPath("$.content[2].status").value("PENDING"));
  }

  @Test
  @DisplayName("[NOT-05] 첫 쪽이 가득 차면 아웃박스 건수는 status 조건을 적용한 수다")
  void listCountAppliesStatus() throws Exception {
    insertOutbox(
        insertNotification("첫 실패", "APPLICATION_ACCEPTED"), "APPLICATION_ACCEPTED", "FAILED");
    insertOutbox(insertNotification("둘째 실패", "JOB_CANCELED"), "JOB_CANCELED", "FAILED");
    insertOutbox(
        insertNotification("대기", "APPLICATION_ACCEPTED"), "APPLICATION_ACCEPTED", "PENDING");

    mockMvc
        .perform(
            get("/api/admin/push-outbox")
                .param("status", "FAILED")
                .param("size", "1")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[NOT-05] 허용 밖 status로 목록을 조회하면 400 INVALID_INPUT, field status")
  void rejectsUnknownStatus() throws Exception {
    mockMvc
        .perform(get("/api/admin/push-outbox").param("status", "UNKNOWN").session(admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("status"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(TYPE_MISMATCH));
  }

  @Test
  @DisplayName(
      "[NOT-05] FAILED 행을 다시 보내면 200이고 PENDING, 시도 0, lastError null, sendAfter와 nextAttemptAt은 초 단위의 지금이다")
  void retryResetsFailedRowToPending() throws Exception {
    long notificationId = insertNotification("다시 보내기 문구", "JOB_CANCELED");
    long id = insertOutbox(notificationId, "JOB_CANCELED", "FAILED");
    jdbc.update(
        "UPDATE notification_outbox SET attempt_count = 5, last_error = 'HTTP 503',"
            + " send_after = ?, next_attempt_at = ?, created_at = ? WHERE id = ?",
        OLD_SEND_AFTER,
        OLD_NEXT_ATTEMPT,
        OLD_CREATED,
        id);
    doReturn(Instant.parse("2031-04-01T03:00:05.999Z")).when(clock).instant();

    mockMvc
        .perform(withToken(post("/api/admin/push-outbox/{id}/retry", id)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.notificationId").value(notificationId))
        .andExpect(jsonPath("$.memberId").value(memberId))
        .andExpect(jsonPath("$.type").value("JOB_CANCELED"))
        .andExpect(jsonPath("$.message").value("다시 보내기 문구"))
        .andExpect(jsonPath("$.status").value("PENDING"))
        .andExpect(jsonPath("$.attemptCount").value(0))
        .andExpect(jsonPath("$.sendAfter").value("2031-04-01T12:00:05+09:00"))
        .andExpect(jsonPath("$.nextAttemptAt").value("2031-04-01T12:00:05+09:00"))
        .andExpect(jsonPath("$.lastError").value(nullValue()))
        .andExpect(jsonPath("$.sentAt").value(nullValue()))
        .andExpect(jsonPath("$.createdAt").value("2031-03-30T08:00:00+09:00"));

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT status, attempt_count, last_error, send_after, next_attempt_at"
                + " FROM notification_outbox WHERE id = ?",
            id);
    assertThat(row)
        .containsEntry("status", "PENDING")
        .containsEntry("attempt_count", 0)
        .containsEntry("last_error", null)
        .containsEntry("send_after", LocalDateTime.of(2031, 4, 1, 12, 0, 5))
        .containsEntry("next_attempt_at", LocalDateTime.of(2031, 4, 1, 12, 0, 5));
  }

  @Test
  @DisplayName("[NOT-05] 보낼 차례가 7일보다 오래된 FAILED 행을 다시 보내면 최근 7일 요약의 대기 건수에 들어간다")
  void retriedOldRowIsCountedInSummary() throws Exception {
    long id =
        insertOutbox(
            insertNotification("오래된 실패", "JOB_CANCELED"),
            "JOB_CANCELED",
            "FAILED",
            LocalDateTime.of(2031, 3, 10, 9, 0));

    mockMvc
        .perform(withToken(post("/api/admin/push-outbox/{id}/retry", id)).session(admin))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/api/admin/push-outbox/summary").session(admin))
        .andExpect(jsonPath("$.pending").value(1))
        .andExpect(jsonPath("$.failed").value(0));
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"PENDING", "SENT", "SKIPPED"})
  @DisplayName("[NOT-05] FAILED가 아닌 {0} 행을 다시 보내면 409 INVALID_STATE이고 행이 그대로다")
  void retryRejectsNonFailedRow(String state) throws Exception {
    long notificationId = insertNotification("바꾸지 않음", "APPLICATION_ACCEPTED");
    long id = insertOutbox(notificationId, "APPLICATION_ACCEPTED", state);
    jdbc.update(
        "UPDATE notification_outbox SET attempt_count = 2, last_error = 'HTTP 503',"
            + " send_after = ?, next_attempt_at = ? WHERE id = ?",
        OLD_SEND_AFTER,
        OLD_NEXT_ATTEMPT,
        id);
    Map<String, Object> before =
        jdbc.queryForMap(
            "SELECT status, attempt_count, last_error, send_after, next_attempt_at, sent_at"
                + " FROM notification_outbox WHERE id = ?",
            id);

    mockMvc
        .perform(withToken(post("/api/admin/push-outbox/{id}/retry", id)).session(admin))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    Map<String, Object> after =
        jdbc.queryForMap(
            "SELECT status, attempt_count, last_error, send_after, next_attempt_at, sent_at"
                + " FROM notification_outbox WHERE id = ?",
            id);
    assertThat(after).isEqualTo(before);
  }

  @Test
  @DisplayName("[NOT-05] 없는 id를 다시 보내면 404 NOT_FOUND다")
  void retryMissingRowIsNotFound() throws Exception {
    mockMvc
        .perform(withToken(post("/api/admin/push-outbox/{id}/retry", 999_999_999L)).session(admin))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[NOT-05] 일반회원은 세 엔드포인트에서 403 FORBIDDEN, 비로그인은 401 UNAUTHORIZED이다")
  void deniesMemberAndAnonymous() throws Exception {
    List<MockHttpServletRequestBuilder> calls =
        List.of(
            withToken(get("/api/admin/push-outbox/summary")),
            withToken(get("/api/admin/push-outbox")),
            withToken(post("/api/admin/push-outbox/{id}/retry", 1L)));

    for (MockHttpServletRequestBuilder call : calls) {
      mockMvc
          .perform(call)
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
      mockMvc
          .perform(call.session(member))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
  }

  private long insertNotification(String message, String type) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          PreparedStatement ps =
              con.prepareStatement(
                  "INSERT INTO notification (member_id, type, message, created_at)"
                      + " VALUES (?, ?, ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, memberId);
          ps.setString(2, type);
          ps.setString(3, message);
          ps.setObject(4, OLD_CREATED);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }

  private long insertOutbox(long notificationId, String type, String status) {
    return insertOutbox(notificationId, type, status, OLD_SEND_AFTER);
  }

  private long insertOutbox(
      long notificationId, String type, String status, LocalDateTime sendAfter) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          PreparedStatement ps =
              con.prepareStatement(
                  "INSERT INTO notification_outbox (notification_id, member_id, type, status,"
                      + " attempt_count, send_after, next_attempt_at, last_error, sent_at,"
                      + " created_at) VALUES (?, ?, ?, ?, 0, ?, ?, ?, ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, notificationId);
          ps.setLong(2, memberId);
          ps.setString(3, type);
          ps.setString(4, status);
          ps.setObject(5, sendAfter);
          ps.setObject(6, OLD_NEXT_ATTEMPT);
          ps.setString(7, "FAILED".equals(status) ? "HTTP 503" : null);
          ps.setObject(
              8, "SENT".equals(status) || "SKIPPED".equals(status) ? NOW.plusSeconds(60) : null);
          ps.setObject(9, OLD_CREATED);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType("application/json")
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
