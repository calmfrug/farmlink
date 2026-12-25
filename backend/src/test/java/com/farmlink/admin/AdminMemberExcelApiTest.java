package com.farmlink.admin;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ExcelReader;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
class AdminMemberExcelApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String EXCEL = "/api/admin/members/excel";
  private static final String XLSX =
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
  private static final int MAX_ROWS = 10_000;
  private static final String SIZE_MESSAGE = "페이지 크기는 1~100 사이로 입력하세요.";
  private static final List<String> HEADER =
      List.of("id", "email", "name", "role", "status", "grade", "region", "createdAt");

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
  @DisplayName(
      "[ADM-03] 회원 5명과 고정 오늘에 status 조건으로 회원 엑셀을 받으면 200, xlsx, 파일 이름 farmlink-members-오늘이고 행 수가 같은 조건 회원 목록의 totalElements와 같다")
  void exportsMembersWithSameCountAsSearch() throws Exception {
    fiveMembers();

    String list =
        mockMvc
            .perform(get("/api/admin/members").param("status", "SUSPENDED").session(admin))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    int totalElements = JsonPath.read(list, "$.totalElements");

    byte[] xlsx =
        excel("status=SUSPENDED")
            .andExpect(status().isOk())
            .andExpect(content().contentType(XLSX))
            .andExpect(
                header()
                    .string(
                        "Content-Disposition",
                        "attachment; filename=\"farmlink-members-20310401.xlsx\""))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    assertThat(totalElements).isEqualTo(3);
    assertThat(ExcelReader.rows(xlsx)).hasSize(1 + totalElements);
  }

  @Test
  @DisplayName("[ADM-03] 회원 엑셀의 첫 행은 회원 열 이름 순서이고 데이터 행은 id 내림차순이며 비밀번호 해시와 phone은 어느 칸에도 없다")
  void headerOrderAndNoSecrets() throws Exception {
    List<Long> ids = fiveMembers();

    List<List<String>> rows = ExcelReader.rows(download("status=SUSPENDED"));

    assertThat(rows.get(0)).containsExactlyElementsOf(HEADER);
    assertThat(rows.subList(1, rows.size()).stream().map(row -> row.get(0)).toList())
        .containsExactly(
            String.valueOf(ids.get(4)), String.valueOf(ids.get(2)), String.valueOf(ids.get(0)));
    List<String> cells = rows.stream().flatMap(List::stream).toList();
    String passwordHash =
        jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, ids.get(0));
    assertThat(cells).contains("m***@farm.com", "김*부");
    assertThat(cells).doesNotContain(passwordHash, "010-1234-5678", "m0@farm.com", "김농부");
  }

  @Test
  @DisplayName("[ADM-03] 관리자 행의 grade 칸과 지역 없는 USER 행의 region 칸은 빈 칸이다")
  void blankGradeForAdminAndBlankRegion() throws Exception {
    long userId = MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");

    List<List<String>> rows = ExcelReader.rows(download());

    assertThat(rows).hasSize(3);
    List<String> userRow = rows.get(1);
    List<String> adminRow = rows.get(2);
    assertThat(userRow.get(0)).isEqualTo(String.valueOf(userId));
    assertThat(userRow.get(5)).isEqualTo("새싹");
    assertThat(userRow.get(6)).isEmpty();
    assertThat(adminRow.get(0)).isEqualTo(String.valueOf(adminId));
    assertThat(adminRow.get(3)).isEqualTo("ADMIN");
    assertThat(adminRow.get(5)).isEmpty();
    assertThat(adminRow.get(7)).isEqualTo("2026-12-01T09:00:00+09:00");
  }

  @Test
  @DisplayName("[ADM-03] 조건에 맞는 회원이 행 한도 10,000명과 같으면 200이고 데이터 행이 10,000개다")
  void exactlyLimitIsOk() throws Exception {
    MemberFixture.insertMany(jdbc, "bulk", MAX_ROWS, "SUSPENDED");

    byte[] xlsx =
        excel("status=SUSPENDED")
            .andExpect(status().isOk())
            .andExpect(content().contentType(XLSX))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    assertThat(ExcelReader.rows(xlsx)).hasSize(1 + MAX_ROWS);
  }

  @Test
  @DisplayName(
      "[ADM-03] [PRV-03] 조건에 맞는 회원이 행 한도 + 1이면 409 TOO_MANY_ROWS JSON이고 xlsx 본문과 Content-Disposition이 없으며 접근 기록이 생기지 않는다")
  void overLimitIsTooManyRows() throws Exception {
    MemberFixture.insertMany(jdbc, "bulk", MAX_ROWS + 1, "SUSPENDED");

    excel("status=SUSPENDED")
        .andExpect(status().isConflict())
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("TOO_MANY_ROWS"))
        .andExpect(header().doesNotExist("Content-Disposition"));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("[ADM-03] 회원 검색과 같은 검증으로 size 101이면 400 INVALID_INPUT(field size)이다")
  void sameValidationAsSearch() throws Exception {
    excel("size=101")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("size")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(SIZE_MESSAGE)))
        .andExpect(header().doesNotExist("Content-Disposition"));
  }

  @Test
  @DisplayName("[ADM-03] USER가 회원 엑셀과 정산 엑셀을 요청하면 둘 다 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");
    MockHttpSession user = login("user@farm.com");

    mockMvc
        .perform(sameOrigin(get(EXCEL)).session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(
            sameOrigin(get("/api/admin/settlements/excel"))
                .param("from", "2031-04-01")
                .param("to", "2031-04-01")
                .session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  private List<Long> fiveMembers() {
    String[] statuses = {"SUSPENDED", "ACTIVE", "SUSPENDED", "ACTIVE", "SUSPENDED"};
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < statuses.length; i++) {
      ids.add(
          MemberFixture.insert(jdbc, passwordEncoder, "m" + i + "@farm.com", "USER", statuses[i]));
    }
    return ids;
  }

  private byte[] download(String... params) throws Exception {
    return excel(params)
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsByteArray();
  }

  private ResultActions excel(String... params) throws Exception {
    var request = sameOrigin(get(EXCEL)).session(admin);
    for (String param : params) {
      int eq = param.indexOf('=');
      request.param(param.substring(0, eq), param.substring(eq + 1));
    }
    return mockMvc.perform(request);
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
