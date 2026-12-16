package com.farmlink.common.code;

import static com.farmlink.support.SecurityTestSupport.session;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class CommonCodeAdminApiTest extends IntegrationTestBase {

  private static final String CODE_MESSAGE = "코드는 영문 대문자, 숫자, _로 20자 이하로 입력하세요.";
  private static final String CODE_NAME_MESSAGE = "코드 이름은 1~50자로 입력하세요.";
  private static final String SORT_ORDER_MESSAGE = "0 이상의 숫자만 입력하세요.";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String USE_YN_MESSAGE = "사용 여부는 Y 또는 N으로 보내세요.";

  static Stream<Arguments> invalidCreates() {
    return Stream.of(
        Arguments.of(
            "{\"code\":\"apple2\",\"codeName\":\"사과2\",\"sortOrder\":1}", "code", CODE_MESSAGE),
        Arguments.of(
            "{\"code\":\"A-B\",\"codeName\":\"사과2\",\"sortOrder\":1}", "code", CODE_MESSAGE),
        Arguments.of(
            "{\"code\":\"" + "A".repeat(21) + "\",\"codeName\":\"사과2\",\"sortOrder\":1}",
            "code",
            CODE_MESSAGE),
        Arguments.of("{\"code\":\"\",\"codeName\":\"사과2\",\"sortOrder\":1}", "code", REQUIRED),
        Arguments.of(
            "{\"code\":\"APPLE2\",\"codeName\":\"" + "가".repeat(51) + "\",\"sortOrder\":1}",
            "codeName",
            CODE_NAME_MESSAGE),
        Arguments.of(
            "{\"code\":\"APPLE2\",\"codeName\":\"\",\"sortOrder\":1}", "codeName", REQUIRED),
        Arguments.of(
            "{\"code\":\"APPLE2\",\"codeName\":\"사과2\",\"sortOrder\":-1}",
            "sortOrder",
            SORT_ORDER_MESSAGE));
  }

  static Stream<Arguments> invalidPatches() {
    return Stream.of(
        Arguments.of("{\"codeName\":null}", "codeName", REQUIRED),
        Arguments.of("{\"sortOrder\":null}", "sortOrder", REQUIRED),
        Arguments.of("{\"useYn\":null}", "useYn", REQUIRED),
        Arguments.of("{\"useYn\":\"X\"}", "useYn", USE_YN_MESSAGE),
        Arguments.of("{\"codeName\":\"" + "가".repeat(51) + "\"}", "codeName", CODE_NAME_MESSAGE),
        Arguments.of("{\"sortOrder\":-1}", "sortOrder", SORT_ORDER_MESSAGE));
  }

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired CommonCodeService service;

  @Test
  @DisplayName("[ADM-01] ADMIN이 CROP에 새 코드를 등록하면 201 CodeItem이고 공개 목록에 나온다")
  void createAppearsInPublicList() throws Exception {
    create("CROP", "{\"code\":\"MELON\",\"codeName\":\"멜론\",\"sortOrder\":11}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.groupCode").value("CROP"))
        .andExpect(jsonPath("$.code").value("MELON"))
        .andExpect(jsonPath("$.codeName").value("멜론"))
        .andExpect(jsonPath("$.sortOrder").value(11))
        .andExpect(jsonPath("$.useYn").value("Y"));

    mockMvc
        .perform(get("/api/codes/CROP"))
        .andExpect(jsonPath("$[*].code", hasItem("MELON")))
        .andExpect(jsonPath("$", hasSize(7)));
  }

  @Test
  @DisplayName("[ADM-01] codeName과 sortOrder를 PATCH하면 공개 목록에 바뀐 이름과 순서로 나온다")
  void patchNameAndOrder() throws Exception {
    update("CROP", "FRUIT", "{\"codeName\":\"홍옥\",\"sortOrder\":99}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.codeName").value("홍옥"))
        .andExpect(jsonPath("$.sortOrder").value(99));

    mockMvc
        .perform(get("/api/codes/CROP"))
        .andExpect(jsonPath("$[5].code").value("FRUIT"))
        .andExpect(jsonPath("$[5].codeName").value("홍옥"))
        .andExpect(jsonPath("$[5].sortOrder").value(99));
  }

  @Test
  @DisplayName("[ADM-01] useYn=N으로 PATCH하면 공개 목록에서 빠지고 관리자 목록에는 N으로 남고 findName은 이름을 준다")
  void disableKeepsRow() throws Exception {
    update("CROP", "FRUIT", "{\"useYn\":\"N\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.useYn").value("N"));

    mockMvc
        .perform(get("/api/codes/CROP"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(5)))
        .andExpect(jsonPath("$[*].code", hasItem("VEGETABLE")))
        .andExpect(jsonPath("$[*].code", not(hasItem("FRUIT"))));
    mockMvc
        .perform(get("/api/admin/codes/CROP").session(session("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(15)))
        .andExpect(jsonPath("$[?(@.code=='FRUIT')].useYn", contains("N")));
    assertThat(service.findNameIncludingInactive("CROP", "FRUIT")).isEqualTo("과수");
  }

  @Test
  @DisplayName("[ADM-01] use_yn=N 코드를 useYn=Y로 PATCH하면 공개 목록에 다시 나온다")
  void enableAgain() throws Exception {
    jdbc.update(
        "UPDATE common_code SET use_yn = 'N' WHERE group_code = 'CROP' AND code = 'VEGETABLE'");

    update("CROP", "VEGETABLE", "{\"useYn\":\"Y\"}").andExpect(status().isOk());

    mockMvc.perform(get("/api/codes/CROP")).andExpect(jsonPath("$[*].code", hasItem("VEGETABLE")));
  }

  @Test
  @DisplayName("[ADM-01] 이미 있는 code를 같은 그룹에 등록하면 409 DUPLICATE이고 field code다")
  void duplicateInGroup() throws Exception {
    create("CROP", "{\"code\":\"FRUIT\",\"codeName\":\"과수\",\"sortOrder\":1}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("code"));
  }

  @Test
  @DisplayName("[ADM-01] 다른 그룹에 있는 code를 이 그룹에 등록하면 201이다")
  void sameCodeInOtherGroup() throws Exception {
    create("WORK_TYPE", "{\"code\":\"FRUIT\",\"codeName\":\"사과 작업\",\"sortOrder\":7}")
        .andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[ADM-01] REPORT_REASON 그룹에 등록하면 409 INVALID_STATE이고 행이 바뀌지 않는다")
  void reportReasonCreateRejected() throws Exception {
    create("REPORT_REASON", "{\"code\":\"NEW\",\"codeName\":\"새 사유\",\"sortOrder\":9}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(reportReasonSnapshot()).hasSize(6).doesNotContain("NEW:새 사유:9:Y");
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"codeName\":\"바꿈\"}", "{}"})
  @DisplayName("[ADM-01] REPORT_REASON 그룹 코드를 PATCH하면 빈 본문이어도 409 INVALID_STATE이고 행이 바뀌지 않는다")
  void reportReasonPatchRejected(String body) throws Exception {
    List<String> before = reportReasonSnapshot();

    update("REPORT_REASON", "NO_SHOW", body)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(reportReasonSnapshot()).isEqualTo(before);
  }

  @Test
  @DisplayName("[ADM-01] ADMIN이 REPORT_REASON 그룹을 조회하면 200이다")
  void reportReasonReadable() throws Exception {
    mockMvc
        .perform(get("/api/admin/codes/REPORT_REASON").session(session("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(6)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"1.5", "1.0", "1e0"})
  @DisplayName(
      "[ADM-01] sortOrder에 소수 표기를 보내 등록하면 400 INVALID_INPUT이고 fieldErrors는 빈 배열이며 저장하지 않는다")
  void fractionalSortOrderOnCreate(String sortOrder) throws Exception {
    create("CROP", "{\"code\":\"MELON\",\"codeName\":\"멜론\",\"sortOrder\":" + sortOrder + "}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM common_code WHERE group_code = 'CROP' AND code = 'MELON'",
                Integer.class))
        .isZero();
  }

  @Test
  @DisplayName(
      "[ADM-01] sortOrder에 소수 표기를 보내 PATCH하면 400 INVALID_INPUT이고 fieldErrors는 빈 배열이며 값이 바뀌지 않는다")
  void fractionalSortOrderOnPatch() throws Exception {
    String before = appleRow();

    update("CROP", "FRUIT", "{\"sortOrder\":1.5}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));

    assertThat(appleRow()).isEqualTo(before);
  }

  @ParameterizedTest
  @MethodSource("invalidCreates")
  @DisplayName("[ADM-01] 잘못된 code, codeName, sortOrder로 등록하면 400 INVALID_INPUT이고 그 field다")
  void invalidCreate(String body, String field, String message) throws Exception {
    create("CROP", body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(1)))
        .andExpect(jsonPath("$.fieldErrors[0].field").value(field))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));
  }

  @Test
  @DisplayName("[ADM-01] 경계 길이의 code 20자와 codeName 50자는 등록된다")
  void boundaryLengthsAccepted() throws Exception {
    create(
            "CROP",
            "{\"code\":\""
                + "A".repeat(20)
                + "\",\"codeName\":\""
                + "가".repeat(50)
                + "\",\"sortOrder\":0}")
        .andExpect(status().isCreated());
  }

  @ParameterizedTest
  @MethodSource("invalidPatches")
  @DisplayName("[ADM-01] 잘못된 PATCH 본문은 400 INVALID_INPUT이고 그 field이며 행이 바뀌지 않는다")
  void invalidPatch(String body, String field, String message) throws Exception {
    String before = appleRow();

    update("CROP", "FRUIT", body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value(field))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));

    assertThat(appleRow()).isEqualTo(before);
  }

  @Test
  @DisplayName("[ADM-01] codeName만 보낸 PATCH는 codeName만 바꾼다")
  void patchOnlyName() throws Exception {
    update("CROP", "FRUIT", "{\"codeName\":\"홍옥\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.codeName").value("홍옥"))
        .andExpect(jsonPath("$.sortOrder").value(1))
        .andExpect(jsonPath("$.useYn").value("Y"));

    assertThat(appleRow()).isEqualTo("홍옥:1:Y");
  }

  @Test
  @DisplayName("[ADM-01] 빈 본문 PATCH는 200이고 현재 값 그대로다")
  void emptyPatch() throws Exception {
    update("CROP", "FRUIT", "{}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.codeName").value("과수"))
        .andExpect(jsonPath("$.sortOrder").value(1))
        .andExpect(jsonPath("$.useYn").value("Y"));

    assertThat(appleRow()).isEqualTo("과수:1:Y");
  }

  @Test
  @DisplayName("[ADM-01] 없는 그룹에 등록하거나 목록을 조회하면 404 NOT_FOUND다")
  void unknownGroup() throws Exception {
    create("NOPE", "{\"code\":\"A\",\"codeName\":\"가\",\"sortOrder\":1}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(get("/api/admin/codes/NOPE").session(session("ADMIN")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[ADM-01] 없는 code를 PATCH하면 404 NOT_FOUND다")
  void unknownCode() throws Exception {
    update("CROP", "NOPE", "{\"codeName\":\"가\"}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[ADM-01] 로그인한 USER가 관리자 코드 API 세 개를 호출하면 403 FORBIDDEN이다")
  void userForbidden() throws Exception {
    var user = session("USER");
    mockMvc
        .perform(get("/api/admin/codes/CROP").session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(
            withToken(post("/api/admin/codes/CROP"))
                .session(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"MELON\",\"codeName\":\"멜론\",\"sortOrder\":11}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(
            withToken(patch("/api/admin/codes/CROP/FRUIT"))
                .session(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"codeName\":\"홍옥\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    assertThat(appleRow()).isEqualTo("과수:1:Y");
  }

  @Test
  @DisplayName("[ADM-01] 비로그인이 관리자 코드 목록을 조회하면 401 UNAUTHORIZED다")
  void anonymousUnauthorized() throws Exception {
    mockMvc
        .perform(get("/api/admin/codes/CROP"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[ADM-01] DELETE는 405 METHOD_NOT_ALLOWED이고 코드가 남아 있다")
  void deleteNotAllowed() throws Exception {
    mockMvc
        .perform(withToken(delete("/api/admin/codes/CROP/FRUIT")).session(session("ADMIN")))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));

    assertThat(appleRow()).isEqualTo("과수:1:Y");
  }

  private ResultActions create(String groupCode, String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/codes/{g}", groupCode))
            .session(session("ADMIN"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions update(String groupCode, String code, String body) throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/admin/codes/{g}/{c}", groupCode, code))
            .session(session("ADMIN"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private String appleRow() {
    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT code_name, sort_order, use_yn FROM common_code"
                + " WHERE group_code = 'CROP' AND code = 'FRUIT'");
    return row.get("code_name") + ":" + row.get("sort_order") + ":" + row.get("use_yn");
  }

  private List<String> reportReasonSnapshot() {
    return jdbc.queryForList(
        "SELECT CONCAT(code, ':', code_name, ':', sort_order, ':', use_yn) FROM common_code"
            + " WHERE group_code = 'REPORT_REASON' ORDER BY code",
        String.class);
  }
}
