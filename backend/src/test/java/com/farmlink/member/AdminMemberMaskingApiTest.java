package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AdminMemberMaskingApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String REASON = "허위 정보로 가입한 사실이 확인됨";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private long adminId;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[PRV-02] 관리자 회원 목록의 phone은 가린 값이고 이메일과 이름은 그대로다")
  void listMasksPhoneButKeepsEmailAndName() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "mask-list@farm.com", "USER", "ACTIVE");

    mockMvc
        .perform(get("/api/admin/members").param("keyword", "mask-list").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].email").value("mask-list@farm.com"))
        .andExpect(jsonPath("$.content[0].name").value("김농부"))
        .andExpect(jsonPath("$.content[0].phone").value("***-****-5678"));
  }

  @Test
  @DisplayName("[PRV-02] 회원 등록·수정·정지·해제·등급 지정·탈퇴 처리 응답의 phone은 모두 가린 값이다")
  void writeResponsesMaskPhone() throws Exception {
    createUser()
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.phone").value("***-****-2222"));
    long userId =
        jdbc.queryForObject(
            "SELECT id FROM member WHERE email = 'write-user@farm.com'", Long.class);

    update(userId, "{\"phone\":\"010-9999-8888\",\"reason\":\"" + REASON + "\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("***-****-8888"));
    action(userId, "suspend")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("***-****-8888"));
    action(userId, "resume")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("***-****-8888"));
    mockMvc
        .perform(
            withToken(put("/api/admin/members/" + userId + "/grade"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"gradeCode\":\"GOOD\",\"reason\":\"우수 활동 회원으로 지정합니다.\","
                        + "\"lockedUntil\":\"2031-04-02\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("***-****-8888"));
    action(userId, "withdraw")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value(org.hamcrest.Matchers.nullValue()));
  }

  @Test
  @DisplayName("[PRV-02] 관리자 회원 상세·본인 MemberMe·수락된 지원의 연락처 공개는 phone 전체 값이다")
  void detailAndMeAndContactDisclosureKeepFullPhone() throws Exception {
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, "poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, passwordEncoder, "worker@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET phone = ? WHERE id = ?", "010-6666-7777", posterId);
    jdbc.update("UPDATE member SET phone = ? WHERE id = ?", "010-4444-5555", workerId);

    mockMvc
        .perform(get("/api/admin/members/" + workerId).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("010-4444-5555"));

    MockHttpSession worker = login("worker@farm.com");
    mockMvc
        .perform(get("/api/members/me").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("010-4444-5555"));

    long jobId = JobFixture.insert(jdbc, posterId, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.poster.phone").value("010-6666-7777"));
    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(login("poster@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicant.phone").value("010-4444-5555"));
  }

  private ResultActions createUser() throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members"))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"email\":\"write-user@farm.com\",\"password\":\"farm5678\",\"name\":\"박농부\","
                    + "\"phone\":\"010-1111-2222\",\"memberType\":\"USER\","
                    + "\"reason\":\"오프라인 신청서로 접수한 회원\"}"));
  }

  private ResultActions update(long userId, String body) throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/admin/members/" + userId))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions action(long userId, String action) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members/" + userId + "/" + action))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"" + REASON + "\"}"));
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
