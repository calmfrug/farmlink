package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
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
class JobDetailApiTest extends SpyBeansIntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private MockHttpSession poster;
  private MockHttpSession other;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
    other = login("other@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[JOB-03] OPEN 공고를 비로그인이 조회하면 200이고 hiddenReason, cancelReason, hasActiveApplications, myApplication은 null이다")
  void anonymousSeesPublicFieldsOnly() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.status").value("OPEN"))
        .andExpect(jsonPath("$.hiddenReason").value(nullValue()))
        .andExpect(jsonPath("$.cancelReason").value(nullValue()))
        .andExpect(jsonPath("$.hasActiveApplications").value(nullValue()))
        .andExpect(jsonPath("$.myApplication").value(nullValue()));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고를 작성자가 아닌 USER가 조회하면 404 NOT_FOUND다")
  void hiddenNotVisibleToOtherUser() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(other))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고를 비로그인이 조회하면 404 NOT_FOUND다")
  void hiddenNotVisibleToAnonymous() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고를 작성자가 조회하면 200이고 hiddenReason이 있다")
  void hiddenVisibleToPoster() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"))
        .andExpect(jsonPath("$.hiddenReason").value("사진이 부족합니다."));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고를 관리자가 조회하면 200이고 hiddenReason이 채워진다")
  void hiddenVisibleToAdminWithReason() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hiddenReason").value("사진이 부족합니다."));
  }

  @Test
  @DisplayName("[JOB-03] (E-05) 작성자가 SUSPENDED인 OPEN 공고를 다른 USER가 조회하면 404 NOT_FOUND다")
  void suspendedPosterHiddenFromOtherUser() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(other))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-03] (E-05) 작성자가 WITHDRAWN인 OPEN 공고를 비로그인이 조회하면 404 NOT_FOUND다")
  void withdrawnPosterHiddenFromAnonymous() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");
    jdbc.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", posterId);

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-03] (E-05) 작성자가 SUSPENDED인 공고를 관리자가 조회하면 200이다")
  void suspendedPosterVisibleToAdmin() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id));
  }

  @Test
  @DisplayName("[JOB-03] CANCELED 공고를 비로그인이 조회하면 200이고 cancelReason은 null이다")
  void canceledVisibleWithoutReason() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "CANCELED");

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.cancelReason").value(nullValue()));
  }

  @Test
  @DisplayName("[JOB-03] OPEN 공고를 작성자가 조회하면 hasActiveApplications가 false로 채워진다")
  void posterSeesActiveApplicationsFlag() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasActiveApplications").value(false));
  }

  @Test
  @DisplayName("[JOB-03] 작업일을 뒤섞어 등록한 공고를 조회하면 workDates가 오름차순이다")
  void workDatesAscending() throws Exception {
    LocalDate base = LocalDate.of(2031, 4, 1);
    long id =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(base.plusDays(9), base, base.plusDays(4)));

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workDayCount").value(3))
        .andExpect(
            jsonPath("$.workDates")
                .value(
                    contains(
                        base.toString(),
                        base.plusDays(4).toString(),
                        base.plusDays(9).toString())));
  }

  @Test
  @DisplayName("[JOB-03] 사진이 여럿인 공고를 조회하면 files는 id 순이고 thumbnailFileId는 가장 작은 파일 id다")
  void filesAndThumbnail() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");
    long first = JobFixture.insertFile(jdbc, id, "stored-a");
    long second = JobFixture.insertFile(jdbc, id, "stored-b");

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.thumbnailFileId").value(first))
        .andExpect(jsonPath("$.files.length()").value(2))
        .andExpect(jsonPath("$.files[0].id").value(first))
        .andExpect(jsonPath("$.files[0].originalName").value("stored-a.png"))
        .andExpect(jsonPath("$.files[1].id").value(second));
  }

  @Test
  @DisplayName("[JOB-03] 없는 id를 조회하면 404 NOT_FOUND다")
  void unknownIdIsNotFound() throws Exception {
    mockMvc
        .perform(get("/api/jobs/{id}", 999999))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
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
