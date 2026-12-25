package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PhoneCipherApiTest extends IntegrationTestBase {

  private static final String SIGNUP_EMAIL = "phone-signup@farm.com";
  private static final String SIGNUP_PASSWORD = "farm1234";
  private static final String SIGNUP_PHONE = "010-1234-5678";
  private static final String UPDATED_PHONE = "010-9876-5432";
  private static final String ADMIN_EMAIL = "phone-admin@farm.com";
  private static final String TARGET_EMAIL = "phone-target@farm.com";
  private static final String POSTER_PHONE = "010-1111-2222";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PhoneCipher phoneCipher;

  @Test
  @DisplayName(
      "[PRV-01] Given 전화번호를 넣은 가입, When POST /api/auth/signup 후 DB를 직접 조회, Then member.phone은 v1:로 시작하는 암호문이고 GET /api/members/me의 phone은 입력한 평문이다")
  void signupStoresCiphertextAndMeReturnsPlaintext() throws Exception {
    signup().andExpect(status().isCreated()).andExpect(jsonPath("$.phone").value(SIGNUP_PHONE));

    String stored = storedPhone(SIGNUP_EMAIL);
    assertThat(stored).startsWith("v1:").doesNotContain(SIGNUP_PHONE);

    mockMvc
        .perform(get("/api/members/me").session(login(SIGNUP_EMAIL, SIGNUP_PASSWORD)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value(SIGNUP_PHONE));
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 가입한 회원, When PATCH /api/members/me로 전화번호를 바꾸고 phone: null로 지움, Then DB 값이 새 암호문, NULL이고 응답은 평문, null이다")
  void updateMeEncryptsNewPhoneAndClearsToNull() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, SIGNUP_EMAIL, "USER", "ACTIVE");
    MockHttpSession session = login(SIGNUP_EMAIL, PASSWORD);

    patchMe(session, "{\"phone\":\"" + UPDATED_PHONE + "\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value(UPDATED_PHONE));
    String stored = storedPhone(SIGNUP_EMAIL);
    assertThat(stored).startsWith("v1:").doesNotContain(UPDATED_PHONE);
    assertThat(phoneCipher.decrypt(stored)).isEqualTo(UPDATED_PHONE);

    patchMe(session, "{\"phone\":null}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value(nullValue()));
    assertThat(storedPhone(SIGNUP_EMAIL)).isNull();
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 관리자 회원 등록·수정으로 만든 전화번호, When DB 조회, Then 암호문이고 GET /api/admin/members/{id}는 평문이다")
  void adminCreateAndUpdateStoreCiphertextAndDetailReturnsPlaintext() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    MockHttpSession admin = login(ADMIN_EMAIL, PASSWORD);

    mockMvc
        .perform(
            withToken(post("/api/admin/members"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"email\":\""
                        + TARGET_EMAIL
                        + "\",\"password\":\"farm5678\",\"name\":\"박농부\","
                        + "\"phone\":\"010-1111-2222\",\"memberType\":\"USER\","
                        + "\"reason\":\"오프라인 신청서로 접수한 회원\"}"))
        .andExpect(status().isCreated());
    long targetId = memberId(TARGET_EMAIL);
    String createdStored = storedPhone(TARGET_EMAIL);
    assertThat(createdStored).startsWith("v1:").doesNotContain("010-1111-2222");
    assertThat(phoneCipher.decrypt(createdStored)).isEqualTo("010-1111-2222");

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + targetId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("010-1111-2222"));

    mockMvc
        .perform(
            withToken(patch("/api/admin/members/" + targetId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"010-2222-3333\",\"reason\":\"본인 요청으로 정보를 정정함\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("***-****-3333"));
    String updatedStored = storedPhone(TARGET_EMAIL);
    assertThat(updatedStored).startsWith("v1:").doesNotContain("010-2222-3333");
    assertThat(phoneCipher.decrypt(updatedStored)).isEqualTo("010-2222-3333");

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + targetId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("010-2222-3333"));
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 수락된 지원과 평문·암호문으로 각각 저장된 구인자 전화번호, When 작업자가 GET /api/applications/{id}, Then 두 경우 모두 poster.phone이 같은 평문이다")
  void acceptedApplicationPosterPhoneReadsPlaintextAndCiphertext() throws Exception {
    long workerId =
        MemberFixture.insert(jdbc, passwordEncoder, "phone-worker@farm.com", "USER", "ACTIVE");
    long plainPoster =
        MemberFixture.insert(jdbc, passwordEncoder, "phone-plain@farm.com", "USER", "ACTIVE");
    long cipherPoster =
        MemberFixture.insert(jdbc, passwordEncoder, "phone-cipher@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET phone = ? WHERE id = ?", POSTER_PHONE, plainPoster);
    jdbc.update(
        "UPDATE member SET phone = ? WHERE id = ?",
        phoneCipher.encrypt(POSTER_PHONE),
        cipherPoster);
    LocalDateTime createdAt = LocalDateTime.of(2031, 3, 1, 9, 0);
    long plainApplication =
        ApplicationFixture.insert(
            jdbc,
            JobFixture.insert(
                jdbc, plainPoster, "OPEN", createdAt, List.of(java.time.LocalDate.of(2031, 4, 1))),
            workerId,
            "ACCEPTED");
    long cipherApplication =
        ApplicationFixture.insert(
            jdbc,
            JobFixture.insert(
                jdbc, cipherPoster, "OPEN", createdAt, List.of(java.time.LocalDate.of(2031, 4, 1))),
            workerId,
            "ACCEPTED");

    MockHttpSession worker = login("phone-worker@farm.com", PASSWORD);
    for (long applicationId : List.of(plainApplication, cipherApplication)) {
      mockMvc
          .perform(get("/api/applications/{id}", applicationId).session(worker))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.poster.phone").value(POSTER_PHONE));
    }
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 수락된 지원과 암호문으로 저장된 작업자 전화번호, When 구인자가 GET /api/applications/{id}, Then applicant.phone이 평문이다")
  void acceptedApplicationApplicantPhoneReadsCiphertext() throws Exception {
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, "phone-poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, passwordEncoder, "phone-worker@farm.com", "USER", "ACTIVE");
    jdbc.update(
        "UPDATE member SET phone = ? WHERE id = ?", phoneCipher.encrypt("010-3333-4444"), workerId);
    long applicationId =
        ApplicationFixture.insert(
            jdbc,
            JobFixture.insert(
                jdbc,
                posterId,
                "OPEN",
                LocalDateTime.of(2031, 3, 1, 9, 0),
                List.of(java.time.LocalDate.of(2031, 4, 1))),
            workerId,
            "ACCEPTED");

    mockMvc
        .perform(
            get("/api/applications/{id}", applicationId)
                .session(login("phone-poster@farm.com", PASSWORD)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicant.phone").value("010-3333-4444"));
  }

  private ResultActions signup() throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/signup"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"email\":\""
                    + SIGNUP_EMAIL
                    + "\",\"password\":\""
                    + SIGNUP_PASSWORD
                    + "\",\"name\":\"김농부\",\"phone\":\""
                    + SIGNUP_PHONE
                    + "\",\"agreeTerms\":true,\"agreePrivacy\":true}"));
  }

  private ResultActions patchMe(MockHttpSession session, String body) throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/members/me"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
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

  private String storedPhone(String email) {
    return jdbc.queryForObject("SELECT phone FROM member WHERE email = ?", String.class, email);
  }

  private long memberId(String email) {
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
  }
}
