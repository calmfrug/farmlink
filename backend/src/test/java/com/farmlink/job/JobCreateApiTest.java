package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.limits.LocationLimits;
import com.farmlink.job.dto.JobInputRules;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class JobCreateApiTest extends SpyBeansIntegrationTestBase {

  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String CODE_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired Clock clock;

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");

  private final JsonMapper json = JsonMapper.builder().build();
  private MockHttpSession user;
  private long userId;
  private LocalDate today;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    userId = MemberFixture.insert(jdbc, passwordEncoder, "poster@farm.com", "USER", "ACTIVE");
    user = login("poster@farm.com");
  }

  @Test
  @DisplayName("[JOB-01] 로그인한 USER가 유효한 입력으로 등록하면 201이고 OPEN, 첫·마지막 작업일은 작업일 최소·최대다")
  void createsOpenJob() throws Exception {
    LocalDate first = today.plusDays(3);
    LocalDate last = today.plusDays(10);
    String response =
        create(
                body(
                    "workDates",
                    List.of(last.toString(), first.toString(), today.plusDays(5).toString())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andExpect(jsonPath("$.firstWorkDate").value(first.toString()))
            .andExpect(jsonPath("$.lastWorkDate").value(last.toString()))
            .andExpect(jsonPath("$.workDayCount").value(3))
            .andExpect(jsonPath("$.remainingHeadcount").value(3))
            .andExpect(jsonPath("$.startTime").value("08:00"))
            .andExpect(jsonPath("$.endTime").value("17:00"))
            .andExpect(jsonPath("$.regionName").value("경북"))
            .andExpect(jsonPath("$.poster.id").value(userId))
            .andExpect(jsonPath("$.poster.completedCount").value(0))
            .andExpect(jsonPath("$.poster.avgRating").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.files").isEmpty())
            .andExpect(jsonPath("$.hasActiveApplications").value(false))
            .andExpect(jsonPath("$.myApplication").value(org.hamcrest.Matchers.nullValue()))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = com.jayway.jsonpath.JsonPath.read(response, "$.id").toString();

    mockMvc
        .perform(get("/api/jobs/" + id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.startTime").value("08:00"))
        .andExpect(jsonPath("$.endTime").value("17:00"));

    Map<String, Object> row =
        jdbc.queryForMap("SELECT status, first_work_date, last_work_date FROM job_post");
    assertThat(row.get("status")).isEqualTo("OPEN");
    assertThat(row.get("first_work_date").toString()).isEqualTo(first.toString());
    assertThat(row.get("last_work_date").toString()).isEqualTo(last.toString());
  }

  @Test
  @DisplayName("[JOB-01] 유효한 입력으로 등록하면 승인 없이 바로 GET /api/jobs 검색에 나온다")
  void createdJobIsSearchable() throws Exception {
    String id =
        com.jayway.jsonpath.JsonPath.read(
                create(body("workDates", List.of(today.plusDays(3).toString())))
                    .andExpect(status().isCreated())
                    .andReturn()
                    .getResponse()
                    .getContentAsString(),
                "$.id")
            .toString();

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(Integer.parseInt(id)))
        .andExpect(jsonPath("$.content[0].status").value("OPEN"));
  }

  @Test
  @DisplayName("[JOB-01] 작업일 3개로 등록하면 job_post_date에 3행이 날짜 그대로 남는다")
  void storesWorkDates() throws Exception {
    List<String> dates =
        List.of(
            today.plusDays(1).toString(),
            today.plusDays(2).toString(),
            today.plusDays(9).toString());

    create(body("workDates", dates))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.workDates").value(contains(dates.toArray())));

    List<String> stored =
        jdbc.queryForList("SELECT work_date FROM job_post_date ORDER BY work_date", String.class);
    assertThat(stored).containsExactlyElementsOf(dates);
  }

  @Test
  @DisplayName(
      "[JOB-01] (E-08) Clock 고정, 오늘 날짜가 든 작업일은 400 INVALID_INPUT, message는 공통 문구, field workDates다")
  void todayIsRejected() throws Exception {
    create(body("workDates", List.of(today.toString(), today.plusDays(2).toString())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.message").value("입력값이 올바르지 않습니다."))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("workDates"))
        .andExpect(
            jsonPath("$.fieldErrors[0].message").value(JobInputRules.WORK_DATES_RANGE_MESSAGE));

    assertThat(jobCount()).isZero();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "title|abcd|제목은 5~100자로 입력하세요.",
        "address|AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA|주소는 200자 이하로 입력하세요.",
        "headcount|0|모집 인원은 1~50명으로 입력하세요.",
        "headcount|51|모집 인원은 1~50명으로 입력하세요.",
        "dailyWage|9000|일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력하세요.",
        "dailyWage|9500|일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력하세요.",
        "dailyWage|10500|일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력하세요.",
        "dailyWage|1001000|일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력하세요.",
        "dailyWage|1000500|일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력하세요.",
        "dailyWage|15500|일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력하세요."
      })
  @DisplayName(
      "[JOB-01] PRD 6절을 벗어난 title, address, headcount, dailyWage는 400 INVALID_INPUT이고 그 field다")
  void invalidFields(String field, String value, String message) throws Exception {
    Object typed =
        "title".equals(field) || "address".equals(field) ? value : Integer.valueOf(value);

    create(body(field, typed))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains(field)))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(message)));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] description이 2001자이면 400 INVALID_INPUT이고 field description이다")
  void tooLongDescription() throws Exception {
    create(body("description", "A".repeat(2001)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("description")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains("설명은 2,000자 이하로 입력하세요.")));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] headcount가 1.5이면 400 INVALID_INPUT이고 fieldErrors가 빈 배열이다")
  void fractionalHeadcount() throws Exception {
    create(body("headcount", 1.5))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors").isEmpty());

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] (ADR-042) headcount가 문자열 \"5\"이면 400 INVALID_INPUT이고 fieldErrors가 빈 배열이다")
  void stringHeadcount() throws Exception {
    create(body("headcount", "5"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors").isEmpty());

    assertThat(jobCount()).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"headcount", "startTime"})
  @DisplayName("[JOB-01] (ADR-042) 숫자·시간 필드가 빈 문자열이면 값 없음으로 받아 400 INVALID_INPUT이고 그 field의 필수 문구다")
  void emptyStringScalar(String field) throws Exception {
    create(body(field, ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains(field)))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] startTime을 빠뜨리면 400 INVALID_INPUT, field startTime이다")
  void missingStartTime() throws Exception {
    Map<String, Object> fields = fields();
    fields.remove("startTime");

    create(json.writeValueAsString(fields))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("startTime"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(REQUIRED));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] use_yn=N인 regionCode는 400 INVALID_INPUT, field regionCode다")
  void inactiveRegionCode() throws Exception {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '47'");

    create(body())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("regionCode"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(CODE_MESSAGE));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] 없는 regionCode는 400 INVALID_INPUT, field regionCode다")
  void unknownRegionCode() throws Exception {
    create(body("regionCode", "99"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("regionCode"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(CODE_MESSAGE));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] 없는 cropCode는 400 INVALID_INPUT, field cropCode다")
  void unknownCropCode() throws Exception {
    create(body("cropCode", "NOPE"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("cropCode"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(CODE_MESSAGE));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] use_yn=N인 workTypeCode는 400 INVALID_INPUT, field workTypeCode다")
  void inactiveWorkTypeCode() throws Exception {
    jdbc.update(
        "UPDATE common_code SET use_yn = 'N' WHERE group_code = 'WORK_TYPE' AND code = 'HARVEST'");

    create(body())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("workTypeCode"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(CODE_MESSAGE));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] ADMIN이 등록하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession admin = login("admin@farm.com");

    mockMvc
        .perform(
            withToken(post("/api/jobs"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] 비로그인이 등록하면 401 UNAUTHORIZED다")
  void anonymousIsUnauthorized() throws Exception {
    mockMvc
        .perform(
            withToken(post("/api/jobs")).contentType(MediaType.APPLICATION_JSON).content(body()))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName(
      "[JOB-01] 공고 OPEN 2, HIDDEN 1, CANCELED 1, CLOSED 1건을 가진 회원의 관리자 상세는 openPostCount 2, postedCount 5다")
  void adminDetailCountsPosts() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession admin = login("admin@farm.com");
    for (String status : List.of("OPEN", "OPEN", "HIDDEN", "CANCELED", "CLOSED")) {
      insertJob(status);
    }

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", userId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.postedCount").value(5))
        .andExpect(jsonPath("$.activity.openPostCount").value(2))
        .andExpect(jsonPath("$.activity.appliedCount").value(0));
  }

  @Test
  @DisplayName(
      "[MEM-05] 공고 OPEN 1, HIDDEN 1, CANCELED 1, COMPLETED 1, CLOSED 2건을 가진 회원의 관리자 상세는 closedPostCount 2다")
  void adminDetailCountsClosedPosts() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession admin = login("admin@farm.com");
    for (String status : List.of("OPEN", "HIDDEN", "CANCELED", "COMPLETED", "CLOSED", "CLOSED")) {
      insertJob(status);
    }

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", userId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.closedPostCount").value(2));
  }

  @Test
  @DisplayName("[JOB-08] 올바른 좌표로 등록하면 201이고 응답과 상세의 latitude·longitude가 보낸 값이다")
  void storesLocation() throws Exception {
    String response =
        create(body())
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.latitude").value(36.56789))
            .andExpect(jsonPath("$.longitude").value(128.725678))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = com.jayway.jsonpath.JsonPath.read(response, "$.id").toString();

    mockMvc
        .perform(get("/api/jobs/" + id).session(user))
        .andExpect(jsonPath("$.latitude").value(36.56789))
        .andExpect(jsonPath("$.longitude").value(128.725678));
  }

  @ParameterizedTest
  @CsvSource({"latitude,longitude", "longitude,latitude"})
  @DisplayName("[JOB-08] 좌표를 빠뜨리거나 한쪽만 넣으면 400 INVALID_INPUT이고 field는 없는 쪽이다")
  void missingLocation(String missing, String kept) throws Exception {
    Map<String, Object> both = fields();
    both.remove(missing);
    create(json.writeValueAsString(both))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains(missing)))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(JobInputRules.REQUIRED)));

    Map<String, Object> none = fields();
    none.remove("latitude");
    none.remove("longitude");
    create(json.writeValueAsString(none))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.fieldErrors[*].field")
                .value(org.hamcrest.Matchers.containsInAnyOrder("latitude", "longitude")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message")
                .value(
                    org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is(JobInputRules.REQUIRED))));

    assertThat(jobCount()).isZero();
  }

  @ParameterizedTest
  @CsvSource({
    "latitude,32.999999",
    "latitude,38.700001",
    "longitude,124.499999",
    "longitude,132.000001"
  })
  @DisplayName("[JOB-08] 범위 밖 좌표는 400 INVALID_INPUT이고 field는 그 필드다")
  void outOfRangeLocation(String field, String value) throws Exception {
    String message =
        "latitude".equals(field)
            ? LocationLimits.LATITUDE_MESSAGE
            : LocationLimits.LONGITUDE_MESSAGE;
    create(body(field, new java.math.BigDecimal(value)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains(field)))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(message)));

    assertThat(jobCount()).isZero();
  }

  @ParameterizedTest
  @CsvSource({"latitude,33.0", "latitude,38.7", "longitude,124.5", "longitude,132.0"})
  @DisplayName("[JOB-08] 좌표 경계값은 201이다")
  void boundaryLocation(String field, String value) throws Exception {
    create(body(field, new java.math.BigDecimal(value))).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[JOB-08] 소수 여덟째 자리까지 쓴 좌표는 여섯째 자리로 반올림해 저장한다")
  void roundsLocation() throws Exception {
    create(body("latitude", new java.math.BigDecimal("36.12345650")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.latitude").value(36.123457));
  }

  @Test
  @DisplayName("[JOB-01] 축산 공고를 세부 작업과 함께 등록하면 201이고 상세와 목록에 세부 작업이 있다")
  void createsLivestockJobWithWorkDetail() throws Exception {
    Map<String, Object> fields = fields();
    fields.put("cropCode", "LIVESTOCK");
    fields.put("workTypeCode", "LIVESTOCK_CARE");
    fields.put("workDetail", "소 백신접종");
    String response =
        create(json.writeValueAsString(fields))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.cropName").value("축산"))
            .andExpect(jsonPath("$.workDetail").value("소 백신접종"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = com.jayway.jsonpath.JsonPath.read(response, "$.id").toString();

    mockMvc
        .perform(get("/api/jobs/" + id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workDetail").value("소 백신접종"));
    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(jsonPath("$.content[0].workDetail").value("소 백신접종"));
  }

  @Test
  @DisplayName("[JOB-01] 세부 작업을 빠뜨리거나 공백만 넣으면 201이고 null이다")
  void blankWorkDetailIsNull() throws Exception {
    create(body())
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.workDetail").value(org.hamcrest.Matchers.nullValue()));
    create(body("workDetail", "   "))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.workDetail").value(org.hamcrest.Matchers.nullValue()));
    assertThat(jdbc.queryForList("SELECT work_detail FROM job_post WHERE work_detail IS NOT NULL"))
        .isEmpty();
  }

  @Test
  @DisplayName("[JOB-01] 세부 작업의 앞뒤 공백은 지우고 저장한다")
  void stripsWorkDetail() throws Exception {
    create(body("workDetail", "  드론 방제 "))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.workDetail").value("드론 방제"));
  }

  @Test
  @DisplayName("[JOB-01] 세부 작업이 상한과 같으면 201이고 1자 넘으면 400 INVALID_INPUT(workDetail)이다")
  void workDetailLength() throws Exception {
    create(body("workDetail", "가".repeat(30))).andExpect(status().isCreated());
    create(body("workDetail", "가".repeat(31)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("workDetail"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("세부 작업은 30자 이하로 입력하세요."));
  }

  @Test
  @DisplayName("[JOB-01] 사용 안 함이 된 옛 품목 코드 APPLE로 등록하면 400 INVALID_INPUT(cropCode)이다")
  void oldCropCodeIsRejected() throws Exception {
    create(body("cropCode", "APPLE"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("cropCode"));
  }

  private void insertJob(String status) {
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address,"
            + " start_time, headcount, daily_wage, first_work_date, last_work_date,"
            + " status, created_at, updated_at) VALUES (?, '사과 수확 일손', '47', 'FRUIT', 'HARVEST',"
            + " '경북 안동시', '08:00', 3, 120000, ?, ?, ?, NOW(), NOW())",
        userId,
        today.plusDays(2),
        today.plusDays(2),
        status);
  }

  @Test
  @DisplayName("[JOB-01] 오늘 0시 이후 등록한 공고가 10건이면 다음 등록은 429 DAILY_LIMIT이고 공고가 늘지 않는다")
  void dailyJobLimitRejects() throws Exception {
    for (int i = 0; i < 10; i++) {
      JobFixture.insert(jdbc, userId, "OPEN", today.atStartOfDay(), List.of(today.plusDays(3)));
    }

    create(body())
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("DAILY_LIMIT"));

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM job_post", Integer.class)).isEqualTo(10);
  }

  @Test
  @DisplayName("[JOB-01] 오늘 등록한 공고 9건과 어제 23:59:59에 등록한 공고, 다른 회원의 오늘 공고가 있으면 등록은 201이다")
  void dailyJobLimitCountsOnlyTodayOfPoster() throws Exception {
    long other = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
    for (int i = 0; i < 9; i++) {
      JobFixture.insert(jdbc, userId, "OPEN", today.atStartOfDay(), List.of(today.plusDays(3)));
      JobFixture.insert(jdbc, other, "OPEN", today.atStartOfDay(), List.of(today.plusDays(3)));
    }
    JobFixture.insert(
        jdbc, userId, "OPEN", today.atStartOfDay().minusSeconds(1), List.of(today.plusDays(3)));
    JobFixture.insert(jdbc, other, "OPEN", today.atStartOfDay(), List.of(today.plusDays(3)));

    create(body()).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[JOB-01] 같은 Idempotency-Key로 본문을 바꿔 다시 등록하면 201이고 처음 공고의 id와 제목을 돌려주며 공고가 늘지 않는다")
  void sameRequestKeyReturnsFirstJob() throws Exception {
    long first = createdId(createWithKey(body(), "key-1").andExpect(status().isCreated()));

    createWithKey(body("title", "배 수확 일손 구합니다"), "key-1")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(first))
        .andExpect(jsonPath("$.title").value("사과 수확 일손 구합니다"));

    assertThat(jobCount()).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT request_key FROM job_post", String.class))
        .isEqualTo("key-1");
  }

  @Test
  @DisplayName("[JOB-01] 다른 Idempotency-Key, 대소문자만 다른 키, 키 없는 등록은 새 공고를 만든다")
  void otherRequestKeyCreatesNewJob() throws Exception {
    long first = createdId(createWithKey(body(), "key-a").andExpect(status().isCreated()));

    long second = createdId(createWithKey(body(), "key-b").andExpect(status().isCreated()));
    long upper = createdId(createWithKey(body(), "KEY-A").andExpect(status().isCreated()));
    long none = createdId(create(body()).andExpect(status().isCreated()));

    assertThat(List.of(first, second, upper, none)).doesNotHaveDuplicates();
    assertThat(jobCount()).isEqualTo(4);
  }

  @Test
  @DisplayName("[JOB-01] 처음 공고에 사진이 있으면 같은 Idempotency-Key의 재등록 응답에 그 사진과 대표 사진이 담긴다")
  void sameRequestKeyReturnsFirstJobWithFiles() throws Exception {
    long first = createdId(createWithKey(body(), "key-1").andExpect(status().isCreated()));
    long fileId = JobFixture.insertFile(jdbc, first, "stored-key-1");

    createWithKey(body(), "key-1")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(first))
        .andExpect(jsonPath("$.files.length()").value(1))
        .andExpect(jsonPath("$.files[0].id").value(fileId))
        .andExpect(jsonPath("$.thumbnailFileId").value(fileId));
  }

  @Test
  @DisplayName("[JOB-01] 같은 Idempotency-Key로 다시 보낸 본문의 작업일이 지금은 범위 밖이어도 400이 아니라 처음 공고를 201로 돌려준다")
  void sameRequestKeySkipsServiceValidation() throws Exception {
    long first = createdId(createWithKey(body(), "key-1").andExpect(status().isCreated()));

    createWithKey(body("workDates", List.of(today.toString())), "key-1")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(first));

    assertThat(jobCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-01] 처음 공고를 지운 뒤 같은 Idempotency-Key로 등록하면 새 공고가 생긴다")
  void sameRequestKeyAfterDeleteCreatesNewJob() throws Exception {
    long first = createdId(createWithKey(body(), "key-1").andExpect(status().isCreated()));
    mockMvc
        .perform(withToken(delete("/api/jobs/" + first)).session(user))
        .andExpect(status().isNoContent());

    long second = createdId(createWithKey(body(), "key-1").andExpect(status().isCreated()));

    assertThat(second).isNotEqualTo(first);
    assertThat(jobCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-01] 다른 회원이 같은 Idempotency-Key로 등록하면 자기 공고가 새로 생긴다")
  void sameRequestKeyOfOtherMemberCreatesOwnJob() throws Exception {
    long mine = createdId(createWithKey(body(), "key-1").andExpect(status().isCreated()));
    long otherId = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
    MockHttpSession other = login("other@farm.com");

    String response =
        mockMvc
            .perform(
                withToken(post("/api/jobs"))
                    .session(other)
                    .header("Idempotency-Key", "key-1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body()))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.poster.id").value(otherId))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(((Number) com.jayway.jsonpath.JsonPath.read(response, "$.id")).longValue())
        .isNotEqualTo(mine);
    assertThat(jobCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("[JOB-01] 하루 한도에 이른 뒤에도 같은 Idempotency-Key로 다시 등록하면 429가 아니라 처음 공고를 201로 돌려준다")
  void sameRequestKeyAtDailyLimitReturnsFirstJob() throws Exception {
    long first = createdId(createWithKey(body(), "key-1").andExpect(status().isCreated()));
    for (int i = 1; i < JobInputRules.JOBS_PER_DAY_MAX; i++) {
      JobFixture.insert(jdbc, userId, "OPEN", today.atStartOfDay(), List.of(today.plusDays(3)));
    }

    createWithKey(body(), "key-1")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(first));

    assertThat(jobCount()).isEqualTo(JobInputRules.JOBS_PER_DAY_MAX);
  }

  @Test
  @DisplayName("[JOB-01] 앞선 조회가 키를 못 찾고 INSERT가 같은 키에서 실패하면 그 키의 공고를 201로 돌려주고 공고가 늘지 않는다")
  void duplicateInsertReturnsFirstJob() throws Exception {
    long first = createdId(createWithKey(body(), "key-1").andExpect(status().isCreated()));
    doReturn(null).doReturn(first).when(jobMapper).findIdByRequestKey(userId, "key-1");

    createWithKey(body(), "key-1")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(first));

    assertThat(jobCount()).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[JOB-01] 같은 키의 처음 공고를 읽는 사이 작업일이 사라지면(삭제와 경쟁) 그 공고를 201로 돌려주지 않고 INSERT 실패는 500이며 공고가 늘지 않는다")
  void firstJobDeletedWhileReadingIsNotReturned() throws Exception {
    long first = createdId(createWithKey(body(), "key-1").andExpect(status().isCreated()));
    doReturn(List.of()).when(jobMapper).findDateSlots(first);

    createWithKey(body(), "key-1").andExpect(status().isInternalServerError());

    assertThat(jobCount()).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "key 1",
        "key_1",
        "키",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
      })
  @DisplayName("[JOB-01] Idempotency-Key가 영문자·숫자·- 1~64자가 아니면 400 INVALID_INPUT이고 공고가 생기지 않는다")
  void invalidRequestKeyIsRejected(String key) throws Exception {
    createWithKey(body(), key)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("Idempotency-Key"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(JobInputRules.REQUEST_KEY_MESSAGE));

    assertThat(jobCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] Idempotency-Key는 영문자·숫자·-로 된 64자까지 받는다")
  void longestRequestKeyIsAccepted() throws Exception {
    String key = "A-" + "9".repeat(62);

    createWithKey(body(), key).andExpect(status().isCreated());

    assertThat(jdbc.queryForObject("SELECT request_key FROM job_post", String.class))
        .isEqualTo(key);
  }

  @Test
  @DisplayName(
      "[JOB-01] 시급 12,000원, 09:00~13:00으로 등록하면 201이고 하루 급여 48,000원, 하루 240분이며 목록에도 같은 값이 나온다")
  void createsHourlyJob() throws Exception {
    create(hourlyBody(12_000, "09:00", "13:00", 0))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.dailyWage").value(48_000))
        .andExpect(jsonPath("$.hourlyWage").value(12_000))
        .andExpect(jsonPath("$.startTime").value("09:00"))
        .andExpect(jsonPath("$.endTime").value("13:00"))
        .andExpect(jsonPath("$.restMinutes").value(0))
        .andExpect(jsonPath("$.workMinutes").value(240));

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].dailyWage").value(48_000))
        .andExpect(jsonPath("$.content[0].hourlyWage").value(12_000))
        .andExpect(jsonPath("$.content[0].startTime").value("09:00"))
        .andExpect(jsonPath("$.content[0].endTime").value("13:00"))
        .andExpect(jsonPath("$.content[0].restMinutes").value(0))
        .andExpect(jsonPath("$.content[0].workMinutes").value(240));
  }

  @Test
  @DisplayName("[JOB-01] 끝나는 시간이 있는 일당 공고는 하루 급여가 보낸 일당이고 쉬는 시간을 뺀 근무 시간이 나온다")
  void createsDailyJobWithEndTime() throws Exception {
    Map<String, Object> fields = fields();
    fields.put("endTime", "17:00");
    fields.put("restMinutes", 60);

    create(json.writeValueAsString(fields))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.dailyWage").value(120_000))
        .andExpect(jsonPath("$.hourlyWage").value(org.hamcrest.Matchers.nullValue()))
        .andExpect(jsonPath("$.restMinutes").value(60))
        .andExpect(jsonPath("$.workMinutes").value(480));
  }

  @ParameterizedTest
  @CsvSource({"5000,09:00,10:50", "100000,08:00,18:10"})
  @DisplayName(
      "[JOB-01] 시급으로 계산한 하루 급여가 10,000원 미만이거나 1,000,000원 초과면 400 INVALID_INPUT(hourlyWage)이다")
  void computedDailyWageOutOfRange(int hourlyWage, String startTime, String endTime)
      throws Exception {
    expectInvalid(
        hourlyBody(hourlyWage, startTime, endTime, 0),
        "hourlyWage",
        JobInputRules.HOURLY_WAGE_DAILY_RANGE_MESSAGE);
  }

  @ParameterizedTest
  @ValueSource(ints = {4_990, 100_010, 12_005})
  @DisplayName("[JOB-01] 시급이 5,000~100,000원 밖이거나 10원 단위가 아니면 400 INVALID_INPUT(hourlyWage)이다")
  void hourlyWageOutOfRule(int hourlyWage) throws Exception {
    expectInvalid(
        hourlyBody(hourlyWage, "09:00", "13:00", 0),
        "hourlyWage",
        JobInputRules.HOURLY_WAGE_MESSAGE);
  }

  @Test
  @DisplayName("[JOB-01] 일당과 시급을 둘 다 보내면 400 INVALID_INPUT(dailyWage)이다")
  void bothWages() throws Exception {
    expectInvalid(body("hourlyWage", 12_000), "dailyWage", JobInputRules.ONE_WAGE_MESSAGE);
  }

  @Test
  @DisplayName("[JOB-01] 일당과 시급을 둘 다 빼면 400 INVALID_INPUT(dailyWage)이다")
  void noWage() throws Exception {
    expectInvalid(body("dailyWage", null), "dailyWage", REQUIRED);
  }

  @Test
  @DisplayName("[JOB-01] 일당 공고도 endTime을 빠뜨리면 400 INVALID_INPUT(endTime)이고 공고가 생기지 않는다")
  void dailyWithoutEndTime() throws Exception {
    Map<String, Object> fields = fields();
    fields.remove("endTime");

    expectInvalid(json.writeValueAsString(fields), "endTime", REQUIRED);
  }

  @Test
  @DisplayName("[JOB-01] 시급 공고에 끝나는 시간이 없으면 400 INVALID_INPUT(endTime)이다")
  void hourlyWithoutEndTime() throws Exception {
    expectInvalid(hourlyBody(12_000, "09:00", null, 0), "endTime", REQUIRED);
  }

  @ParameterizedTest
  @ValueSource(strings = {"09:00", "08:50"})
  @DisplayName("[JOB-01] 끝나는 시간이 시작 시간과 같거나 빠르면 400 INVALID_INPUT(endTime)이다")
  void endTimeNotAfterStartTime(String endTime) throws Exception {
    expectInvalid(
        hourlyBody(12_000, "09:00", endTime, 0), "endTime", JobInputRules.END_TIME_MESSAGE);
  }

  @Test
  @DisplayName("[JOB-01] 쉬는 시간이 근무 시간과 같으면 400 INVALID_INPUT(restMinutes)이다")
  void restAsLongAsWork() throws Exception {
    expectInvalid(
        hourlyBody(12_000, "09:00", "11:00", 120),
        "restMinutes",
        JobInputRules.REST_TOO_LONG_MESSAGE);
  }

  @ParameterizedTest
  @ValueSource(ints = {-10, 250, 15})
  @DisplayName("[JOB-01] 쉬는 시간이 0~240분 밖이거나 10분 단위가 아니면 400 INVALID_INPUT(restMinutes)이다")
  void restMinutesOutOfRule(int restMinutes) throws Exception {
    expectInvalid(
        hourlyBody(12_000, "09:00", "18:00", restMinutes),
        "restMinutes",
        JobInputRules.REST_MINUTES_MESSAGE);
  }

  private void expectInvalid(String body, String field, String message) throws Exception {
    create(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains(field)))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(message)));

    assertThat(jobCount()).isZero();
  }

  private String hourlyBody(int hourlyWage, String startTime, String endTime, int restMinutes) {
    Map<String, Object> fields = fields();
    fields.remove("dailyWage");
    fields.put("hourlyWage", hourlyWage);
    fields.put("startTime", startTime);
    fields.put("endTime", endTime);
    fields.put("restMinutes", restMinutes);
    return json.writeValueAsString(fields);
  }

  private ResultActions createWithKey(String body, String key) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/jobs"))
            .session(user)
            .header("Idempotency-Key", key)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private long createdId(ResultActions result) throws Exception {
    String response = result.andReturn().getResponse().getContentAsString();
    return ((Number) com.jayway.jsonpath.JsonPath.read(response, "$.id")).longValue();
  }

  private ResultActions create(String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/jobs"))
            .session(user)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private Map<String, Object> fields() {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("title", "사과 수확 일손 구합니다");
    fields.put("regionCode", "47");
    fields.put("cropCode", "FRUIT");
    fields.put("workTypeCode", "HARVEST");
    fields.put("address", "경북 안동시 임동면 사과로 12");
    fields.put("latitude", 36.567890);
    fields.put("longitude", 128.725678);
    fields.put("startTime", "08:00");
    fields.put("endTime", "17:00");
    fields.put("headcount", 3);
    fields.put("dailyWage", 120000);
    fields.put("description", "점심 제공");
    fields.put("workDates", List.of(today.plusDays(2).toString()));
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

  private int jobCount() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM job_post", Integer.class);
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
