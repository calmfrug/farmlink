package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class SeekerPostCreateApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String CODE_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";
  private static final String WAGE_MESSAGE = "희망 일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력해 주세요.";

  private static final String HOURLY_WAGE_MESSAGE = "희망 시급은 5,000~100,000원 사이에서 10원 단위로 입력해 주세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private final JsonMapper json = JsonMapper.builder().build();
  private MockHttpSession user;
  private long userId;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    userId = MemberFixture.insert(jdbc, passwordEncoder, "seeker@farm.com", "USER", "ACTIVE");
    user = login("seeker@farm.com");
  }

  @Test
  @DisplayName(
      "[SEK-01] ACTIVE 회원이 유효한 입력으로 등록하면 201 OPEN이고 first·lastAvailableDate가 날짜의 최소·최대, availableDates가 오름차순이다")
  void createsOpenPost() throws Exception {
    LocalDate first = TODAY.plusDays(2);
    LocalDate middle = TODAY.plusDays(5);
    LocalDate last = TODAY.plusDays(9);

    create(body("availableDates", List.of(last.toString(), first.toString(), middle.toString())))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("OPEN"))
        .andExpect(jsonPath("$.inProgress").value(true))
        .andExpect(jsonPath("$.firstAvailableDate").value(first.toString()))
        .andExpect(jsonPath("$.lastAvailableDate").value(last.toString()))
        .andExpect(jsonPath("$.availableDayCount").value(3))
        .andExpect(
            jsonPath("$.availableDates")
                .value(contains(first.toString(), middle.toString(), last.toString())))
        .andExpect(jsonPath("$.regionName").value("경북"))
        .andExpect(jsonPath("$.workTypeCode").value("HARVEST"))
        .andExpect(jsonPath("$.seeker.id").value(userId))
        .andExpect(jsonPath("$.seeker.completedCount").value(0))
        .andExpect(jsonPath("$.seeker.noShowCount90d").value(0))
        .andExpect(jsonPath("$.mine").value(true))
        .andExpect(jsonPath("$.offerable").value(false));

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT status, first_available_date, last_available_date, created_at FROM seeker_post"
                + " WHERE member_id = ?",
            userId);
    assertThat(row.get("status")).isEqualTo("OPEN");
    assertThat(row.get("first_available_date").toString()).isEqualTo(first.toString());
    assertThat(row.get("last_available_date").toString()).isEqualTo(last.toString());
    assertThat(row.get("created_at")).isEqualTo(LocalDateTime.of(2031, 3, 10, 12, 0));
    assertThat(storedDates()).containsExactly(first, middle, last);
  }

  static Stream<Arguments> invalidDates() {
    List<String> fifteen =
        IntStream.rangeClosed(1, 15).mapToObj(d -> TODAY.plusDays(d).toString()).toList();
    return Stream.of(
        Arguments.of(List.of(TODAY.toString()), "고를 수 있는 날짜 범위를 벗어났어요. 날짜를 다시 골라 주세요."),
        Arguments.of(
            List.of(TODAY.plusDays(61).toString()), "고를 수 있는 날짜 범위를 벗어났어요. 날짜를 다시 골라 주세요."),
        Arguments.of(fifteen, "일할 수 있는 날은 최대 14일까지 골라 주세요."),
        Arguments.of(
            List.of(TODAY.plusDays(3).toString(), TODAY.plusDays(3).toString()),
            "같은 날짜가 두 번 들어 있어요. 중복을 지워 주세요."));
  }

  @ParameterizedTest
  @MethodSource("invalidDates")
  @DisplayName(
      "[SEK-01] (E-24) Clock 고정, 오늘·오늘 + 61일·15개·중복 날짜로 등록하면 400 INVALID_INPUT이고 field availableDates다")
  void invalidAvailableDates(List<String> dates, String message) throws Exception {
    create(body("availableDates", dates))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("availableDates")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(message)));

    assertThat(postCount()).isZero();
  }

  static Stream<Arguments> invalidFields() {
    return Stream.of(
        Arguments.of("desiredWage", 9000, WAGE_MESSAGE),
        Arguments.of("desiredWage", 1_000_001, WAGE_MESSAGE),
        Arguments.of("desiredWage", 10_500, WAGE_MESSAGE),
        Arguments.of("title", "사과수확", "제목은 5~100자로 입력하세요."),
        Arguments.of("title", "     ", REQUIRED),
        Arguments.of("intro", "가".repeat(1001), "소개는 1,000자 이하로 입력해 주세요."));
  }

  @ParameterizedTest
  @MethodSource("invalidFields")
  @DisplayName(
      "[SEK-01] desiredWage 9,000·1,000,001·10,500, title 4자·공백만, intro 1001자로 등록하면 400 INVALID_INPUT이고 field가 그 필드다")
  void invalidFieldsAreRejected(String field, Object value, String message) throws Exception {
    create(body(field, value))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains(field)))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(message)));

    assertThat(postCount()).isZero();
  }

  @Test
  @DisplayName("[SEK-01] desiredWageType HOURLY와 12,000원으로 등록하면 201이고 두 값이 응답과 DB에 있다")
  void createsHourlyPost() throws Exception {
    create(wageBody("HOURLY", 12_000))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.desiredWage").value(12_000))
        .andExpect(jsonPath("$.desiredWageType").value("HOURLY"));

    assertThat(storedWage())
        .containsEntry("desired_wage", 12_000)
        .containsEntry("desired_wage_type", "HOURLY");
  }

  @Test
  @DisplayName("[SEK-01] desiredWageType 없이 등록하면 400 INVALID_INPUT이고 field가 desiredWageType 하나다")
  void missingWageTypeIsRejected() throws Exception {
    Map<String, Object> fields = fields();
    fields.remove("desiredWageType");

    create(json.writeValueAsString(fields))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("desiredWageType")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));

    assertThat(postCount()).isZero();
  }

  @ParameterizedTest
  @CsvSource({"HOURLY, 5000", "HOURLY, 100000", "DAILY, 10000", "DAILY, 1000000"})
  @DisplayName("[SEK-01] 방식마다 범위의 양 끝 금액은 201이다")
  void wageBoundsAreAccepted(String type, int wage) throws Exception {
    create(wageBody(type, wage))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.desiredWage").value(wage))
        .andExpect(jsonPath("$.desiredWageType").value(type));
  }

  @ParameterizedTest
  @CsvSource({"HOURLY, 110000", "HOURLY, 4990", "HOURLY, 12005", "DAILY, 5000"})
  @DisplayName(
      "[SEK-01] HOURLY 110,000·4,990·12,005원, DAILY 5,000원으로 등록하면 400 INVALID_INPUT이고 field desiredWage다")
  void wageOutsideTypeRangeIsRejected(String type, int wage) throws Exception {
    create(wageBody(type, wage))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("desiredWage")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message")
                .value(contains("HOURLY".equals(type) ? HOURLY_WAGE_MESSAGE : WAGE_MESSAGE)));

    assertThat(postCount()).isZero();
  }

  @Test
  @DisplayName("[SEK-01] workTypeCode를 비우고 등록하면 201이고 workTypeCode·workTypeName이 null이다")
  void workTypeIsOptional() throws Exception {
    Map<String, Object> fields = fields();
    fields.remove("workTypeCode");

    create(json.writeValueAsString(fields))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.workTypeCode").value(nullValue()))
        .andExpect(jsonPath("$.workTypeName").value(nullValue()));

    assertThat(
            jdbc.queryForObject(
                "SELECT work_type_code FROM seeker_post WHERE member_id = ?", String.class, userId))
        .isNull();
  }

  @Test
  @DisplayName("[SEK-01] 없는 regionCode로 등록하면 400 INVALID_INPUT이고 field regionCode다")
  void unknownRegionCode() throws Exception {
    create(body("regionCode", "99"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("regionCode"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(CODE_MESSAGE));

    assertThat(postCount()).isZero();
  }

  @Test
  @DisplayName("[SEK-01] (E-24) 진행 중 구직 글이 있는 회원이 또 등록하면 409 DUPLICATE이고 message가 API 판정 순서 5의 문구다")
  void inProgressPostIsDuplicate() throws Exception {
    SeekerPostFixture.insert(
        jdbc, userId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(TODAY));

    create(body())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.message").value("이미 게시 중인 구직 글이 있어요. 그 글을 고치거나 마감한 뒤 새로 써 주세요."));

    assertThat(postCount()).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[SEK-01] (E-24) Clock 고정, 날짜가 모두 지난 OPEN 구직 글만 있으면 등록은 201이고 이전 글은 CLOSED, closed_at이 Clock 시각이다")
  void expiredOpenPostIsClosed() throws Exception {
    long previous =
        SeekerPostFixture.insert(
            jdbc, userId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(TODAY.minusDays(1)));

    create(body()).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("OPEN"));

    Map<String, Object> row =
        jdbc.queryForMap("SELECT status, closed_at FROM seeker_post WHERE id = ?", previous);
    assertThat(row.get("status")).isEqualTo("CLOSED");
    assertThat(row.get("closed_at")).isEqualTo(LocalDateTime.of(2031, 3, 10, 12, 0));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM seeker_post WHERE member_id = ? AND status = 'OPEN'",
                Integer.class,
                userId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-01] 관리자가 등록하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession admin = login("admin@farm.com");

    mockMvc
        .perform(
            withToken(post("/api/seeker-posts"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(postCount()).isZero();
  }

  @Test
  @DisplayName("[SEK-01] 새 작업 종류 MACHINE으로 구직 글을 등록하면 201이다")
  void createsWithNewWorkType() throws Exception {
    create(body("workTypeCode", "MACHINE"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.workTypeCode").value("MACHINE"))
        .andExpect(jsonPath("$.workTypeName").value("농기계·드론 작업"));
  }

  @Test
  @DisplayName(
      "[SEK-01] 오늘 0시 이후 등록한 구직 글이 3건이면 지금 진행 중인 글이 없어도 다음 등록은 429 DAILY_LIMIT이고 글이 늘지 않는다")
  void dailySeekerPostLimitRejects() throws Exception {
    for (int i = 0; i < 3; i++) {
      SeekerPostFixture.insert(
          jdbc, userId, "CLOSED", TODAY.atStartOfDay(), List.of(TODAY.plusDays(2)));
    }

    create(body())
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("DAILY_LIMIT"));

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seeker_post", Integer.class)).isEqualTo(3);
  }

  @Test
  @DisplayName("[SEK-01] 오늘 등록한 구직 글 2건과 어제 23:59:59에 등록한 글, 다른 회원의 오늘 글이 있으면 등록은 201이다")
  void dailySeekerPostLimitCountsOnlyTodayOfMember() throws Exception {
    long other = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
    for (int i = 0; i < 2; i++) {
      SeekerPostFixture.insert(
          jdbc, userId, "CLOSED", TODAY.atStartOfDay(), List.of(TODAY.plusDays(2)));
    }
    SeekerPostFixture.insert(
        jdbc, userId, "CLOSED", TODAY.atStartOfDay().minusSeconds(1), List.of(TODAY.plusDays(2)));
    SeekerPostFixture.insert(
        jdbc, other, "CLOSED", TODAY.atStartOfDay(), List.of(TODAY.plusDays(2)));

    create(body()).andExpect(status().isCreated());
  }

  private ResultActions create(String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/seeker-posts"))
            .session(user)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private Map<String, Object> fields() {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("title", "주말 사과 수확 가능해요");
    fields.put("regionCode", "47");
    fields.put("workTypeCode", "HARVEST");
    fields.put("desiredWage", 120000);
    fields.put("desiredWageType", "DAILY");
    fields.put("availableDates", List.of(TODAY.plusDays(2).toString()));
    fields.put("intro", "사과 수확 경험이 3년 있어요.");
    return fields;
  }

  private String body() {
    return json.writeValueAsString(fields());
  }

  private String body(String key, Object value) {
    Map<String, Object> fields = fields();
    fields.put(key, value);
    return json.writeValueAsString(fields);
  }

  private String wageBody(String type, int wage) {
    Map<String, Object> fields = fields();
    fields.put("desiredWageType", type);
    fields.put("desiredWage", wage);
    return json.writeValueAsString(fields);
  }

  private Map<String, Object> storedWage() {
    return jdbc.queryForMap(
        "SELECT desired_wage, desired_wage_type FROM seeker_post WHERE member_id = ?", userId);
  }

  private int postCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM seeker_post WHERE member_id = ?", Integer.class, userId);
  }

  private List<LocalDate> storedDates() {
    return jdbc.queryForList(
        "SELECT d.available_date FROM seeker_post_date d JOIN seeker_post p ON p.id ="
            + " d.seeker_post_id WHERE p.member_id = ? AND p.status = 'OPEN' ORDER BY"
            + " d.available_date",
        LocalDate.class,
        userId);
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
