package com.farmlink.admin;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AdminPendingCountsApiTest extends IntegrationTestBase {

  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime EARLY = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDateTime LATE = LocalDateTime.of(2031, 3, 5, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private long userId;
  private long otherId;
  private long adminId;

  @BeforeEach
  void setUp() {
    userId = MemberFixture.insert(jdbc, encoder, "pending-user@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insertCounterpart(jdbc, "pending-other@farm.com");
    adminId = MemberFixture.insert(jdbc, encoder, "pending-admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName("[ADM-02] 접수된 신고 2건과 처리한 신고 1건이면 reports.count는 2이고 oldestAt은 접수된 신고 중 이른 쪽이다")
  void countsReceivedReports() throws Exception {
    ReportFixture.insert(jdbc, userId, otherId, LATE);
    ReportFixture.insert(jdbc, otherId, userId, EARLY);
    ReportFixture.insertProcessed(
        jdbc, userId, adminId, "DISMISSED", adminId, EARLY.minusDays(3), LATE);

    pendingCounts("pending-admin@farm.com")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.reports.count").value(2))
        .andExpect(jsonPath("$.reports.oldestAt").value("2031-03-01T09:00:00+09:00"));
  }

  @Test
  @DisplayName("[ADM-02] 접수된 이의, 재설정 요청, 가려진 공고와 구직 글을 세고 판정한 이의와 내린 글은 세지 않는다")
  void countsOtherTargets() throws Exception {
    dispute(WORK_DATE);
    long resolved = dispute(WORK_DATE.plusDays(1));
    jdbc.update(
        "UPDATE attendance_dispute SET status = 'DISMISSED' WHERE application_id = ?", resolved);
    jdbc.update("UPDATE member SET password_reset_requested_at = ? WHERE id = ?", LATE, userId);
    jdbc.update("UPDATE member SET password_reset_requested_at = ? WHERE id = ?", EARLY, otherId);
    blind("job_post", JobFixture.insert(jdbc, userId, "OPEN"), LATE);
    blind("job_post", JobFixture.insert(jdbc, userId, "HIDDEN"), EARLY);
    blind("seeker_post", seekerPost(userId, "OPEN"), LATE);
    blind("seeker_post", seekerPost(otherId, "HIDDEN"), EARLY);

    pendingCounts("pending-admin@farm.com")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.disputes.count").value(1))
        .andExpect(jsonPath("$.disputes.oldestAt").value("2031-04-01T11:00:00+09:00"))
        .andExpect(jsonPath("$.passwordResets.count").value(2))
        .andExpect(jsonPath("$.passwordResets.oldestAt").value("2031-03-01T09:00:00+09:00"))
        .andExpect(jsonPath("$.blindedJobs.count").value(1))
        .andExpect(jsonPath("$.blindedJobs.oldestAt").value("2031-03-05T09:00:00+09:00"))
        .andExpect(jsonPath("$.blindedSeekerPosts.count").value(1))
        .andExpect(jsonPath("$.blindedSeekerPosts.oldestAt").value("2031-03-05T09:00:00+09:00"));
  }

  @Test
  @DisplayName("[ADM-02] 처리할 일이 없으면 count는 0이고 oldestAt은 null이다")
  void emptyTargets() throws Exception {
    ResultActions result = pendingCounts("pending-admin@farm.com").andExpect(status().isOk());

    for (String target :
        List.of("reports", "disputes", "passwordResets", "blindedJobs", "blindedSeekerPosts")) {
      result
          .andExpect(jsonPath("$." + target + ".count").value(0))
          .andExpect(jsonPath("$." + target + ".oldestAt").value(nullValue()));
    }
  }

  @Test
  @DisplayName("[ADM-02] 일반회원이 처리할 건수를 조회하면 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    pendingCounts("pending-user@farm.com")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[ADM-02] 처리할 건수는 처리할 일이 없는 회원과 글을 읽지 않는다")
  void readsOnlyPendingRows() throws SQLException {
    for (int i = 0; i < 300; i++) {
      long memberId = MemberFixture.insertCounterpart(jdbc, "pending-" + i + "@farm.com");
      JobFixture.insert(jdbc, memberId, "OPEN");
      seekerPost(memberId, "OPEN");
    }
    MapperQuery query =
        MapperQuery.of(
            sqlSessionFactory, "com.farmlink.admin.mapper.StatsMapper.countPending", Map.of());

    long read = query.rowsRead(DataSourceUtils.getConnection(jdbc.getDataSource()));

    assertThat(read).isLessThanOrEqualTo(40);
  }

  private long dispute(LocalDate workDate) {
    long jobId = JobFixture.insert(jdbc, otherId, "CLOSED", EARLY, List.of(workDate));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, userId, "ACCEPTED");
    WorkScheduleFixture.disputed(jdbc, applicationId, userId, otherId, workDate);
    return applicationId;
  }

  private long seekerPost(long memberId, String status) {
    return SeekerPostFixture.insert(jdbc, memberId, status, EARLY, List.of(WORK_DATE));
  }

  private void blind(String table, long id, LocalDateTime at) {
    jdbc.update("UPDATE " + table + " SET blinded_at = ? WHERE id = ?", at, id);
  }

  private ResultActions pendingCounts(String email) throws Exception {
    return mockMvc.perform(get("/api/admin/pending-counts").session(login(email)));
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
