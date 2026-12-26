package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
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
class SeekerPostUpdateApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  private static final String DAILY_WAGE_MESSAGE =
      "희망 일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력해 주세요.";
  private static final String HOURLY_WAGE_MESSAGE = "희망 시급은 5,000~100,000원 사이에서 10원 단위로 입력해 주세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private MockHttpSession author;
  private long authorId;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    authorId = MemberFixture.insert(jdbc, passwordEncoder, "seeker@farm.com", "USER", "ACTIVE");
    author = login("seeker@farm.com");
  }

  @Test
  @DisplayName(
      "[SEK-01] 작성자가 title과 availableDates만 PATCH하면 200이고 두 필드와 first·last 날짜만 바뀌며 seeker_post_date가 새 날짜와 같다")
  void patchesTitleAndDates() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(1), TODAY.plusDays(2)));
    LocalDate first = TODAY.plusDays(4);
    LocalDate last = TODAY.plusDays(8);

    patchPost(
            id,
            author,
            """
            {"title":"평일 오전 선별 작업 가능해요","availableDates":["%s","%s"]}
            """
                .formatted(last, first))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("평일 오전 선별 작업 가능해요"))
        .andExpect(jsonPath("$.firstAvailableDate").value(first.toString()))
        .andExpect(jsonPath("$.lastAvailableDate").value(last.toString()))
        .andExpect(jsonPath("$.availableDates").value(contains(first.toString(), last.toString())));

    Map<String, Object> row = jdbc.queryForMap("SELECT * FROM seeker_post WHERE id = ?", id);
    assertThat(row.get("title")).isEqualTo("평일 오전 선별 작업 가능해요");
    assertThat(row.get("first_available_date").toString()).isEqualTo(first.toString());
    assertThat(row.get("last_available_date").toString()).isEqualTo(last.toString());
    assertThat(row.get("region_code")).isEqualTo("47");
    assertThat(row.get("work_type_code")).isEqualTo("HARVEST");
    assertThat(row.get("desired_wage")).isEqualTo(120000);
    assertThat(row.get("intro")).isEqualTo("사과 수확 경험이 3년 있어요.");
    assertThat(row.get("status")).isEqualTo("OPEN");
    assertThat(row.get("updated_at")).isEqualTo(LocalDateTime.of(2031, 3, 10, 12, 0));
    assertThat(dates(id)).containsExactly(first, last);
  }

  @Test
  @DisplayName(
      "[SEK-01] (E-24) Clock 고정, 지난 날짜가 섞인 OPEN 글에 availableDates 없이 title만 PATCH하면 200이고 날짜를 다시 검사하지 않는다")
  void titleOnlySkipsDateCheck() throws Exception {
    long id = openPost(List.of(TODAY.minusDays(2), TODAY.plusDays(3)));

    patchPost(id, author, "{\"title\":\"주말 배 수확도 가능해요\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("주말 배 수확도 가능해요"))
        .andExpect(
            jsonPath("$.availableDates")
                .value(contains(TODAY.minusDays(2).toString(), TODAY.plusDays(3).toString())));

    assertThat(dates(id)).containsExactly(TODAY.minusDays(2), TODAY.plusDays(3));
  }

  @Test
  @DisplayName("[SEK-01] workTypeCode·intro가 있는 글에 둘을 null로 PATCH하면 둘 다 null이다")
  void nullClearsOptionalFields() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(2)));

    patchPost(id, author, "{\"workTypeCode\":null,\"intro\":null}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workTypeCode").value(nullValue()))
        .andExpect(jsonPath("$.workTypeName").value(nullValue()))
        .andExpect(jsonPath("$.intro").value(nullValue()));

    Map<String, Object> row =
        jdbc.queryForMap("SELECT work_type_code, intro FROM seeker_post WHERE id = ?", id);
    assertThat(row.get("work_type_code")).isNull();
    assertThat(row.get("intro")).isNull();
  }

  @Test
  @DisplayName("[SEK-01] title을 null로 PATCH하면 400 INVALID_INPUT이고 field title이다")
  void nullTitleIsRejected() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(2)));

    patchPost(id, author, "{\"title\":null}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("title")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));

    assertThat(title(id)).isEqualTo("주말 사과 수확 가능해요");
  }

  @Test
  @DisplayName(
      "[SEK-01] 일당 글에 desiredWageType만 HOURLY로 PATCH하면 400 INVALID_INPUT이고 field desiredWage이며 글이 그대로다")
  void changingWageTypeNeedsWage() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(2)));

    rejectsWage(patchPost(id, author, "{\"desiredWageType\":\"HOURLY\"}"), REQUIRED);

    assertThat(wage(id)).isEqualTo("DAILY 120000");
    assertThat(updatedAt(id)).isEqualTo(CREATED_AT);
  }

  @Test
  @DisplayName("[SEK-01] 일당 글에 HOURLY와 12,000원을 함께 PATCH하면 200이고 두 값이 바뀐다")
  void changesWageTypeWithWage() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(2)));

    patchPost(id, author, "{\"desiredWageType\":\"HOURLY\",\"desiredWage\":12000}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.desiredWage").value(12000))
        .andExpect(jsonPath("$.desiredWageType").value("HOURLY"));

    assertThat(wage(id)).isEqualTo("HOURLY 12000");
  }

  @Test
  @DisplayName("[SEK-01] 시급 글에 desiredWage만 PATCH하면 시급 범위로 검사해 13,000원은 200이고 120,000원은 400이다")
  void wageOnlyIsCheckedByStoredType() throws Exception {
    long id = hourlyPost();

    patchPost(id, author, "{\"desiredWage\":13000}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.desiredWage").value(13000))
        .andExpect(jsonPath("$.desiredWageType").value("HOURLY"));
    rejectsWage(patchPost(id, author, "{\"desiredWage\":120000}"), HOURLY_WAGE_MESSAGE);

    assertThat(wage(id)).isEqualTo("HOURLY 13000");
  }

  @Test
  @DisplayName("[SEK-01] 일당 글에 desiredWage만 12,500원으로 PATCH하면 일당 단위로 검사해 400(field desiredWage)이다")
  void dailyWageOnlyIsCheckedByStoredType() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(2)));

    rejectsWage(patchPost(id, author, "{\"desiredWage\":12500}"), DAILY_WAGE_MESSAGE);

    assertThat(wage(id)).isEqualTo("DAILY 120000");
  }

  @Test
  @DisplayName("[SEK-01] HOURLY와 110,000원을 함께 PATCH하면 400 INVALID_INPUT이고 field desiredWage다")
  void wageOutsideRequestedTypeIsRejected() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(2)));

    rejectsWage(
        patchPost(id, author, "{\"desiredWageType\":\"HOURLY\",\"desiredWage\":110000}"),
        HOURLY_WAGE_MESSAGE);

    assertThat(wage(id)).isEqualTo("DAILY 120000");
  }

  @Test
  @DisplayName("[SEK-01] CLOSED 글에 HOURLY와 110,000원을 함께 PATCH하면 상태보다 먼저 400(field desiredWage)이다")
  void wageWithTypeIsCheckedBeforeStatus() throws Exception {
    long id = postOf("CLOSED", authorId);

    rejectsWage(
        patchPost(id, author, "{\"desiredWageType\":\"HOURLY\",\"desiredWage\":110000}"),
        HOURLY_WAGE_MESSAGE);
  }

  @Test
  @DisplayName("[SEK-01] 시급 글에 같은 방식만 PATCH하면 금액 없이도 200이고 값이 그대로다")
  void sameWageTypeNeedsNoWage() throws Exception {
    long id = hourlyPost();

    patchPost(id, author, "{\"desiredWageType\":\"HOURLY\"}").andExpect(status().isOk());

    assertThat(wage(id)).isEqualTo("HOURLY 12000");
  }

  @Test
  @DisplayName(
      "[SEK-01] desiredWageType을 null로 PATCH하면 400 INVALID_INPUT이고 field desiredWageType이다")
  void nullWageTypeIsRejected() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(2)));

    patchPost(id, author, "{\"desiredWageType\":null}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("desiredWageType")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
  }

  @Test
  @DisplayName("[SEK-01] 빈 본문으로 PATCH하면 400 INVALID_INPUT이다")
  void emptyBodyIsRejected() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(2)));

    patchPost(id, author, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors").isEmpty());

    assertThat(updatedAt(id)).isEqualTo(CREATED_AT);
  }

  @Test
  @DisplayName("[SEK-01] 작성자가 마감하면 200 CLOSED이고 closed_at이 Clock 시각이다")
  void authorCloses() throws Exception {
    long id = openPost(List.of(TODAY.plusDays(2)));

    closePost(id, author)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"))
        .andExpect(jsonPath("$.inProgress").value(false));

    Map<String, Object> row =
        jdbc.queryForMap("SELECT status, closed_at FROM seeker_post WHERE id = ?", id);
    assertThat(row.get("status")).isEqualTo("CLOSED");
    assertThat(row.get("closed_at")).isEqualTo(LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[SEK-01] CLOSED 글을 다시 마감하면 409 INVALID_STATE다")
  void closingClosedIsInvalidState() throws Exception {
    long id = postOf("CLOSED", authorId);

    closePost(id, author)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(updatedAt(id)).isEqualTo(CREATED_AT);
  }

  @Test
  @DisplayName("[SEK-01] CLOSED 글을 PATCH하면 409 INVALID_STATE다")
  void patchingClosedIsInvalidState() throws Exception {
    long id = postOf("CLOSED", authorId);

    patchPost(id, author, "{\"title\":\"주말 배 수확도 가능해요\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(title(id)).isEqualTo("주말 사과 수확 가능해요");
  }

  @Test
  @DisplayName("[SEK-01] 다른 회원의 OPEN 글을 PATCH·마감하면 403 FORBIDDEN이다")
  void otherMemberIsForbidden() throws Exception {
    long otherId = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
    long id = postOf("OPEN", otherId);

    patchPost(id, author, "{\"title\":\"주말 배 수확도 가능해요\"}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    closePost(id, author)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(title(id)).isEqualTo("주말 사과 수확 가능해요");
    assertThat(statusOf(id)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[SEK-01] 작성자가 정지된 다른 회원의 글을 PATCH·마감하면 404 NOT_FOUND다")
  void suspendedAuthorsPostIsNotFound() throws Exception {
    long otherId =
        MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "SUSPENDED");
    long id = postOf("OPEN", otherId);

    patchPost(id, author, "{\"title\":\"주말 배 수확도 가능해요\"}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    closePost(id, author)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(title(id)).isEqualTo("주말 사과 수확 가능해요");
    assertThat(statusOf(id)).isEqualTo("OPEN");
  }

  private long openPost(List<LocalDate> dates) {
    return SeekerPostFixture.insert(jdbc, authorId, "OPEN", CREATED_AT, dates);
  }

  private long hourlyPost() {
    long id = openPost(List.of(TODAY.plusDays(2)));
    jdbc.update(
        "UPDATE seeker_post SET desired_wage_type = 'HOURLY', desired_wage = 12000 WHERE id = ?",
        id);
    return id;
  }

  private static void rejectsWage(ResultActions result, String message) throws Exception {
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("desiredWage")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(message)));
  }

  private String wage(long id) {
    return jdbc.queryForObject(
        "SELECT CONCAT(desired_wage_type, ' ', desired_wage) FROM seeker_post WHERE id = ?",
        String.class,
        id);
  }

  private long postOf(String status, long memberId) {
    return SeekerPostFixture.insert(jdbc, memberId, status, CREATED_AT, List.of(TODAY.plusDays(2)));
  }

  private ResultActions patchPost(long id, MockHttpSession session, String body) throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/seeker-posts/{id}", id))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions closePost(long id, MockHttpSession session) throws Exception {
    return mockMvc.perform(withToken(post("/api/seeker-posts/{id}/close", id)).session(session));
  }

  private List<LocalDate> dates(long id) {
    return jdbc.queryForList(
        "SELECT available_date FROM seeker_post_date WHERE seeker_post_id = ? ORDER BY"
            + " available_date",
        LocalDate.class,
        id);
  }

  private String title(long id) {
    return jdbc.queryForObject("SELECT title FROM seeker_post WHERE id = ?", String.class, id);
  }

  private String statusOf(long id) {
    return jdbc.queryForObject("SELECT status FROM seeker_post WHERE id = ?", String.class, id);
  }

  private LocalDateTime updatedAt(long id) {
    return jdbc.queryForObject(
        "SELECT updated_at FROM seeker_post WHERE id = ?", LocalDateTime.class, id);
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
