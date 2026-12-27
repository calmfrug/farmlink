package com.farmlink.report;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReportListApiTest extends IntegrationTestBase {

  private static final LocalDateTime EARLIER = LocalDateTime.of(2031, 3, 20, 9, 0);
  private static final LocalDateTime LATER = LocalDateTime.of(2031, 3, 25, 9, 0);
  private static final LocalDateTime PROCESSED_AT = LocalDateTime.of(2031, 3, 26, 10, 30);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long cId;
  private long dId;
  private long adminId;

  @BeforeEach
  void setUp() {
    aId = MemberFixture.insert(jdbc, encoder, "a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "c@farm.com", "USER", "ACTIVE");
    dId = MemberFixture.insert(jdbc, encoder, "d@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName(
      "[RPT-03] A가 낸 신고 2건과 C가 낸 신고 1건이 있을 때 A가 내 신고 목록을 보면 A의 2건만 최신순으로 오고 status·adminComment·processedAt이 있다")
  void listsOwnReportsNewestFirst() throws Exception {
    long older =
        ReportFixture.insertProcessed(jdbc, aId, bId, "ACCEPTED", adminId, EARLIER, PROCESSED_AT);
    long newer = ReportFixture.insert(jdbc, aId, dId, LATER);
    ReportFixture.insert(jdbc, cId, bId, LATER.plusDays(1));

    mockMvc
        .perform(get("/api/reports/mine").session(login("a@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[0].id").value(newer))
        .andExpect(jsonPath("$.content[0].status").value("RECEIVED"))
        .andExpect(jsonPath("$.content[0].target.id").value(dId))
        .andExpect(jsonPath("$.content[1].id").value(older))
        .andExpect(jsonPath("$.content[1].status").value("ACCEPTED"))
        .andExpect(jsonPath("$.content[1].adminComment").value("사실을 확인했습니다."))
        .andExpect(jsonPath("$.content[1].processedAt").value("2031-03-26T10:30:00+09:00"))
        .andExpect(jsonPath("$.content[1].reasonName").value("노쇼"))
        .andExpect(jsonPath("$.content[1].createdAt").value("2031-03-20T09:00:00+09:00"));
  }

  @Test
  @DisplayName("[PRV-02] (E-44) 내 신고 목록의 대상 이름은 가린 이름이고 탈퇴한 대상은 탈퇴회원이다")
  void masksTargetName() throws Exception {
    jdbc.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", dId);
    ReportFixture.insert(jdbc, aId, bId, EARLIER);
    ReportFixture.insert(jdbc, aId, dId, LATER);

    mockMvc
        .perform(get("/api/reports/mine").session(login("a@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].target.name").value("탈퇴회원"))
        .andExpect(jsonPath("$.content[1].target.name").value("김*부"));
  }

  @Test
  @DisplayName("[RPT-03] 첫 쪽이 가득 차면 내 신고 건수는 신고자 조건을 적용한 수다")
  void listCountAppliesReporter() throws Exception {
    ReportFixture.insert(jdbc, aId, bId, EARLIER);
    ReportFixture.insert(jdbc, aId, dId, LATER);
    ReportFixture.insert(jdbc, cId, bId, LATER.plusDays(1));

    mockMvc
        .perform(get("/api/reports/mine").param("size", "1").session(login("a@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[RPT-03] A가 B를 신고했을 때 B가 내 신고 목록을 보면 200이고 A의 신고가 목록에 없다")
  void targetDoesNotSeeReport() throws Exception {
    ReportFixture.insert(jdbc, aId, bId, EARLIER);

    mockMvc
        .perform(get("/api/reports/mine").session(login("b@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.content.length()").value(0));
  }

  @Test
  @DisplayName("[RPT-03] 신고 1건을 신고자가 조회하면 200 본문을 먼저 단언한 뒤 항목에 reporter 필드가 없다")
  void itemHasNoReporter() throws Exception {
    long id = ReportFixture.insert(jdbc, aId, bId, EARLIER);

    mockMvc
        .perform(get("/api/reports/mine").session(login("a@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(id))
        .andExpect(jsonPath("$.content[0].target.id").value(bId))
        .andExpect(jsonPath("$.content[0].reporter").doesNotExist())
        .andExpect(jsonPath("$.content[0].reporterId").doesNotExist());
  }

  @Test
  @DisplayName("[RPT-03] ADMIN이 GET /api/reports/mine을 호출하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    mockMvc
        .perform(get("/api/reports/mine").session(login("admin@farm.com")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"101", "0", "-1"})
  @DisplayName("[RPT-03] size가 상한 + 1, 0, 음수이면 400 INVALID_INPUT(field size)이다 (D54)")
  void invalidSizeIsInvalidInput(String size) throws Exception {
    mockMvc
        .perform(get("/api/reports/mine").param("size", size).session(login("a@farm.com")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("size"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("페이지 크기는 1~100 사이로 입력하세요."));
  }

  @Test
  @DisplayName("[RPT-03] 신고가 없는 회원이 내 신고 목록을 보면 content 빈 배열, totalElements 0, totalPages 0이다")
  void emptyList() throws Exception {
    mockMvc
        .perform(get("/api/reports/mine").session(login("c@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0))
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.totalPages").value(0));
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
