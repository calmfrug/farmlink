package com.farmlink.common.code;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class CommonCodeApiTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "REGION|11:서울,26:부산,27:대구,28:인천,29:광주,30:대전,31:울산,36:세종,41:경기,51:강원,43:충북,44:충남,52:전북,46:전남,47:경북,48:경남,50:제주",
        "CROP|FRUIT:과수,VEGETABLE:채소,GRAIN:식량작물,SPECIAL:특용작물,LIVESTOCK:축산,ETC:기타",
        "WORK_TYPE|HARVEST:수확,SOW_PLANT:파종·정식,THINNING:적과·순지르기,WEEDING:제초,PACKING:포장·선별,PEST_CONTROL:방제,MACHINE:농기계·드론 작업,LIVESTOCK_CARE:가축 관리,FACILITY:시설 작업,ETC:기타",
        "REPORT_REASON|NO_SHOW:노쇼,UNPAID:임금 미지급,ABUSE:폭언,FAKE_POST:허위 공고,BAD_POST:부적절한 글,ETC:기타"
      })
  @DisplayName("[ADM-01] 비로그인이 코드를 조회하면 초기 데이터가 표 순서대로 온다")
  void anonymousReadsSeedCodes(String groupCode, String expected) throws Exception {
    List<String[]> rows = Arrays.stream(expected.split(",")).map(v -> v.split(":")).toList();

    var result =
        mockMvc
            .perform(get("/api/codes/{g}", groupCode))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(rows.size())));
    for (int i = 0; i < rows.size(); i++) {
      result
          .andExpect(jsonPath("$[%d].groupCode".formatted(i)).value(groupCode))
          .andExpect(jsonPath("$[%d].code".formatted(i)).value(rows.get(i)[0]))
          .andExpect(jsonPath("$[%d].codeName".formatted(i)).value(rows.get(i)[1]))
          .andExpect(jsonPath("$[%d].sortOrder".formatted(i)).value(i + 1))
          .andExpect(jsonPath("$[%d].useYn".formatted(i)).value("Y"));
    }
  }

  @Test
  @DisplayName("[ADM-01] 초기 그룹은 4개이고 이름이 표와 같으며 모두 사용 중이다")
  void seedGroups() {
    List<String> groups =
        jdbc.queryForList(
            "SELECT CONCAT(group_code, ':', group_name, ':', use_yn) FROM common_code_group",
            String.class);

    assertThat(groups)
        .containsExactlyInAnyOrder(
            "REGION:지역:Y", "CROP:품목:Y", "WORK_TYPE:작업 종류:Y", "REPORT_REASON:신고 사유:Y");
  }

  @Test
  @DisplayName("(ID 없음) 코드 응답은 브라우저만 10분 동안 보관한다")
  void codesAreKeptByBrowserForTenMinutes() throws Exception {
    mockMvc
        .perform(get("/api/codes/{g}", "CROP"))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "max-age=600, private"));
  }

  @Test
  @DisplayName("[ADM-01] 사용 안 함 코드는 목록에 없다")
  void inactiveCodeIsHidden() throws Exception {
    jdbc.update(
        "UPDATE common_code SET use_yn = 'N' WHERE group_code = 'CROP' AND code = 'VEGETABLE'");

    mockMvc
        .perform(get("/api/codes/CROP"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].code", not(hasItem("VEGETABLE"))))
        .andExpect(jsonPath("$", hasSize(5)));
  }

  @Test
  @DisplayName("[ADM-01] 목록은 sort_order 순이다")
  void listFollowsSortOrder() throws Exception {
    jdbc.update(
        "UPDATE common_code SET sort_order = CASE code WHEN 'FRUIT' THEN 2 ELSE 1 END"
            + " WHERE group_code = 'CROP' AND code IN ('FRUIT', 'VEGETABLE')");

    mockMvc
        .perform(get("/api/codes/CROP"))
        .andExpect(jsonPath("$[0].code").value("VEGETABLE"))
        .andExpect(jsonPath("$[1].code").value("FRUIT"));
  }

  @Test
  @DisplayName("[ADM-01] 그룹이 사용 안 함이면 빈 배열이다")
  void inactiveGroupReturnsEmpty() throws Exception {
    jdbc.update("UPDATE common_code_group SET use_yn = 'N' WHERE group_code = 'CROP'");

    mockMvc
        .perform(get("/api/codes/CROP"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(0)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"NOPE", "crop"})
  @DisplayName("[ADM-01] 없는 그룹과 대소문자가 다른 그룹은 404 NOT_FOUND다")
  void unknownGroupIs404(String groupCode) throws Exception {
    mockMvc
        .perform(get("/api/codes/{g}", groupCode))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"USER", "ADMIN"})
  @DisplayName("[ADM-01] 로그인한 회원과 관리자도 조회할 수 있다")
  void signedInUsersCanRead(String role) throws Exception {
    mockMvc
        .perform(get("/api/codes/REGION").with(user("member").roles(role)))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("V1 마이그레이션이 성공으로 기록된다")
  void migrationV1Succeeded() {
    Integer count =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1",
            Integer.class);

    assertThat(count).isEqualTo(1);
  }
}
