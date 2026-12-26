package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.cursor.CursorToken;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SeekerPostSearchApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private MockHttpSession viewer;
  private int seq;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    MemberFixture.insert(jdbc, passwordEncoder, "viewer@farm.com", "USER", "ACTIVE");
    viewer = login("viewer@farm.com");
  }

  @Test
  @DisplayName("[SEK-02] Clock 고정, 진행 중 글·지난 OPEN·CLOSED·HIDDEN·정지 회원의 글 중 진행 중 글만 최신순으로 온다")
  void searchReturnsOnlyInProgressNewestFirst() throws Exception {
    long older = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long newer = seed("ACTIVE", "OPEN", 5, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("ACTIVE", "OPEN", 6, "47", "HARVEST", 100000, TODAY.minusDays(1));
    seed("ACTIVE", "CLOSED", 7, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("ACTIVE", "HIDDEN", 8, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("SUSPENDED", "OPEN", 9, "47", "HARVEST", 100000, TODAY.plusDays(2));

    mockMvc
        .perform(get("/api/seeker-posts").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) newer, (int) older)))
        .andExpect(jsonPath("$.content[0].inProgress").value(true));
  }

  @Test
  @DisplayName("[SEK-02] workTypeCode=HARVEST로 검색하면 HARVEST 글과 작업 종류를 비운 글만 온다")
  void workTypeFilterIncludesBlank() throws Exception {
    long harvest = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long blank = seed("ACTIVE", "OPEN", 2, "47", null, 100000, TODAY.plusDays(2));
    seed("ACTIVE", "OPEN", 3, "47", "WEEDING", 100000, TODAY.plusDays(2));

    mockMvc
        .perform(get("/api/seeker-posts").param("workTypeCode", "HARVEST").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) blank, (int) harvest)));
  }

  @Test
  @DisplayName("[SEK-02] regionCode를 반복해 47과 11을 주면 두 지역 글이 오고 다른 지역 글은 빠진다")
  void regionFilterAcceptsMultipleCodes() throws Exception {
    long gyeongbuk = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long seoul = seed("ACTIVE", "OPEN", 2, "11", "HARVEST", 100000, TODAY.plusDays(2));
    seed("ACTIVE", "OPEN", 3, "26", "HARVEST", 100000, TODAY.plusDays(2));

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("regionCode", "47")
                .param("regionCode", "11")
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) seoul, (int) gyeongbuk)));
  }

  @Test
  @DisplayName("[SEK-02] workTypeCode를 HARVEST와 PRUNING으로 주면 두 종류 글과 작업 종류를 비운 글이 온다")
  void workTypeFilterAcceptsMultipleCodes() throws Exception {
    long harvest = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long pruning = seed("ACTIVE", "OPEN", 2, "47", "PRUNING", 100000, TODAY.plusDays(2));
    long blank = seed("ACTIVE", "OPEN", 3, "47", null, 100000, TODAY.plusDays(2));
    seed("ACTIVE", "OPEN", 4, "47", "WEEDING", 100000, TODAY.plusDays(2));

    mockMvc
        .perform(
            get("/api/seeker-posts").param("workTypeCode", "HARVEST", "PRUNING").session(viewer))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[*].id").value(contains((int) blank, (int) pruning, (int) harvest)));
  }

  @Test
  @DisplayName("[SEK-02] 없는 지역 코드만 주면 오류 없이 0건이다")
  void regionFilterWithUnknownCodeReturnsEmpty() throws Exception {
    seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));

    mockMvc
        .perform(get("/api/seeker-posts").param("regionCode", "99").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0));
  }

  @Test
  @DisplayName("[SEK-02] 날짜가 3/1·3/20인 글과 3/12인 글에 dateFrom=3/10, dateTo=3/15면 3/12인 글만 온다")
  void periodMatchesOnlyPostWithDateInside() throws Exception {
    seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(1), day(20));
    long inside = seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, day(12));

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("dateFrom", day(10).toString())
                .param("dateTo", day(15).toString())
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) inside)));
  }

  @Test
  @DisplayName("[SEK-02] 날짜가 3/1·3/20인 글과 3/12인 글에 dateFrom만 3/15면 3/20이 있는 글만 온다")
  void periodDateFromOnly() throws Exception {
    long later = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(1), day(20));
    seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, day(12));

    mockMvc
        .perform(get("/api/seeker-posts").param("dateFrom", day(15).toString()).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) later)));
  }

  @Test
  @DisplayName("[SEK-02] 오늘이 3/10이고 날짜가 3/12·3/20인 글과 3/10인 글에 dateTo만 3/15면 3/12·3/10이 있는 글만 온다")
  void periodDateToOnly() throws Exception {
    seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(20), day(25));
    long inside = seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, day(12), day(20));
    long today = seed("ACTIVE", "OPEN", 3, "47", "HARVEST", 100000, day(10));

    mockMvc
        .perform(get("/api/seeker-posts").param("dateTo", day(15).toString()).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) today, (int) inside)));
  }

  @Test
  @DisplayName(
      "[SEK-02] 오늘이 3/10이고 날짜가 3/1·3/20인 진행 중 글에 dateTo=3/9면 나오지 않고 dateFrom=3/1&dateTo=3/20이면 나온다")
  void periodIgnoresPastDates() throws Exception {
    long post = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(1), day(20));

    mockMvc
        .perform(get("/api/seeker-posts").param("dateTo", day(9).toString()).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0))
        .andExpect(jsonPath("$.content.length()").value(0));
    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("dateFrom", day(1).toString())
                .param("dateTo", day(20).toString())
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) post)));
  }

  @Test
  @DisplayName("[SEK-02] 양 끝이 날짜와 같은 기간(3/12~3/12, 3/20~3/20)은 그 날짜를 가진 글을 포함한다")
  void periodBoundsAreInclusive() throws Exception {
    long both = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(12), day(20));
    seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, day(15));

    for (int day : new int[] {12, 20}) {
      mockMvc
          .perform(
              get("/api/seeker-posts")
                  .param("dateFrom", day(day).toString())
                  .param("dateTo", day(day).toString())
                  .session(viewer))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.content.length()").value(1))
          .andExpect(jsonPath("$.content[*].id").value(contains((int) both)));
    }
  }

  @Test
  @DisplayName("[SEK-02] dateFrom이 dateTo보다 늦으면 400 INVALID_INPUT이고 field dateTo의 문구는 공고 검색과 같다")
  void reversedPeriodIsRejected() throws Exception {
    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("dateFrom", day(15).toString())
                .param("dateTo", day(10).toString())
                .session(viewer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("dateTo"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("시작일이 종료일보다 늦습니다. 기간을 다시 고르세요."));
  }

  @ParameterizedTest
  @CsvSource({
    "+10000-01-01, , dateFrom",
    ", +10000-01-01, dateTo",
    "0999-12-31, , dateFrom",
    "0999-12-31, +10000-01-01, dateFrom",
    "+10000-01-01, 2031-03-01, dateFrom"
  })
  @DisplayName("[SEK-02] dateFrom·dateTo가 MySQL DATE 범위 밖이면 400이고 둘 다 밖이면 field dateFrom 하나만 온다")
  void periodOutOfRangeIsRejected(String dateFrom, String dateTo, String field) throws Exception {
    MockHttpServletRequestBuilder request = get("/api/seeker-posts").session(viewer);
    if (dateFrom != null) {
      request.param("dateFrom", dateFrom);
    }
    if (dateTo != null) {
      request.param("dateTo", dateTo);
    }
    mockMvc
        .perform(request)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value(field))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("선택할 수 없는 날짜입니다. 날짜를 다시 고르세요."));
  }

  @Test
  @DisplayName("[SEK-02] dateFrom=1000-01-01, dateTo=9999-12-31이면 범위 안이라 200이다")
  void periodBoundsAreAccepted() throws Exception {
    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("dateFrom", "1000-01-01")
                .param("dateTo", "9999-12-31")
                .session(viewer))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("[SEK-02] keyword와 지역·기간을 함께 주면 모두 AND고, 지역이 다르거나 기간 밖·차단·정지 회원의 글은 건수에도 없다")
  void keywordCombinesWithOtherFilters() throws Exception {
    long match = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(12));
    seed("ACTIVE", "OPEN", 2, "41", "HARVEST", 100000, day(12));
    seed("ACTIVE", "OPEN", 3, "47", "HARVEST", 100000, day(25));
    long blocked = seed("ACTIVE", "OPEN", 4, "47", "HARVEST", 100000, day(12));
    seed("SUSPENDED", "OPEN", 5, "47", "HARVEST", 100000, day(12));
    long admin = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    long viewerId =
        jdbc.queryForObject("SELECT id FROM member WHERE email = 'viewer@farm.com'", Long.class);
    BlockFixture.active(jdbc, viewerId, ownerOf(blocked), admin);

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("keyword", "사과")
                .param("regionCode", "47")
                .param("dateFrom", day(10).toString())
                .param("dateTo", day(15).toString())
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value((int) match));
  }

  @Test
  @DisplayName(
      "[SEK-02] maxWage=120000이면 100,000원 글만 오고 maxWage=-1이면 400 INVALID_INPUT(field maxWage)이다")
  void maxWageFilterAndValidation() throws Exception {
    long cheap = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 130000, TODAY.plusDays(2));

    mockMvc
        .perform(get("/api/seeker-posts").param("maxWage", "120000").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) cheap)));
    mockMvc
        .perform(get("/api/seeker-posts").param("maxWage", "-1").session(viewer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("maxWage"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("희망 급여는 0 이상으로 입력해 주세요."));
  }

  @Test
  @DisplayName(
      "[SEK-02] 일당 글과 시급 글이 있을 때 wageType=HOURLY&maxWage=13000이면 13,000원 이하 시급 글만, maxWage=130000만 주면 일당 글만 온다")
  void maxWageComparesWithinWageType() throws Exception {
    long daily = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long hourly = seedHourly(2, 13000);
    seedHourly(3, 13010);

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("wageType", "HOURLY")
                .param("maxWage", "13000")
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) hourly)))
        .andExpect(jsonPath("$.content[0].desiredWage").value(13000))
        .andExpect(jsonPath("$.content[0].desiredWageType").value("HOURLY"));
    mockMvc
        .perform(get("/api/seeker-posts").param("maxWage", "130000").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) daily)));
  }

  @Test
  @DisplayName("[SEK-02] wageType만 주면 그 방식의 글만, 둘 다 없으면 두 방식의 글이 모두 온다")
  void wageTypeFilter() throws Exception {
    long daily = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long hourly = seedHourly(2, 13000);

    mockMvc
        .perform(get("/api/seeker-posts").param("wageType", "HOURLY").session(viewer))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) hourly)));
    mockMvc
        .perform(get("/api/seeker-posts").param("wageType", "DAILY").session(viewer))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) daily)));
    mockMvc
        .perform(get("/api/seeker-posts").session(viewer))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) hourly, (int) daily)));
  }

  @Test
  @DisplayName("[SEK-02] 허용 목록 밖의 wageType으로 검색하면 400 INVALID_INPUT이고 field wageType이다")
  void unknownWageTypeIsRejected() throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts").param("wageType", "MONTHLY").session(viewer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("wageType")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains("형식이 맞지 않습니다. 값을 확인하세요.")));
  }

  @Test
  @DisplayName("[SEK-02] 조건을 함께 주면 모두 AND로 적용된다")
  void combinedFiltersAreAnded() throws Exception {
    LocalDate target = TODAY.plusDays(2);
    long match = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, target);
    seed("ACTIVE", "OPEN", 2, "41", "HARVEST", 100000, target);
    seed("ACTIVE", "OPEN", 3, "47", "WEEDING", 100000, target);
    seed("ACTIVE", "OPEN", 4, "47", "HARVEST", 130000, target);
    seed("ACTIVE", "OPEN", 5, "47", "HARVEST", 100000, TODAY.plusDays(4));

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("regionCode", "47")
                .param("workTypeCode", "HARVEST")
                .param("dateFrom", target.toString())
                .param("dateTo", target.toString())
                .param("maxWage", "120000")
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value((int) match));
  }

  @Test
  @DisplayName("[SEK-02] 비로그인이 검색하면 401 UNAUTHORIZED다")
  void anonymousSearchIsUnauthorized() throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[SEK-02] 관리자 검색은 진행 중·작성자 ACTIVE 조건만 쓰고 차단은 걸러내지 않는다")
  void adminSearchIgnoresBlocks() throws Exception {
    long admin = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    long blocked = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long other = seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("ACTIVE", "CLOSED", 3, "47", "HARVEST", 100000, TODAY.plusDays(2));
    seed("SUSPENDED", "OPEN", 4, "47", "HARVEST", 100000, TODAY.plusDays(2));
    long blockedOwner = ownerOf(blocked);
    BlockFixture.active(jdbc, admin, blockedOwner, admin);

    mockMvc
        .perform(get("/api/seeker-posts").session(login("admin@farm.com")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[*].id").value(containsInAnyOrder((int) blocked, (int) other)));
  }

  @Test
  @DisplayName("[SEK-02] 차단 상대의 id가 조회자보다 작든 크든 글이 목록과 건수에서 빠지고, 해제한 차단의 글은 온다")
  void blockedWritersAreExcludedInBothDirections() throws Exception {
    long lowerBlocked = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(12));
    long middle = MemberFixture.insert(jdbc, passwordEncoder, "middle@farm.com", "USER", "ACTIVE");
    long higherBlocked = seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, day(12));
    long released = seed("ACTIVE", "OPEN", 3, "47", "HARVEST", 100000, day(12));
    long other = seed("ACTIVE", "OPEN", 4, "47", "HARVEST", 100000, day(12));
    long admin = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    BlockFixture.active(jdbc, middle, ownerOf(lowerBlocked), admin);
    BlockFixture.active(jdbc, middle, ownerOf(higherBlocked), admin);
    BlockFixture.released(jdbc, middle, ownerOf(released), admin);

    mockMvc
        .perform(get("/api/seeker-posts").session(login("middle@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) other, (int) released)));
  }

  @Test
  @DisplayName("[SEK-02] 등록 시각이 같은 글 셋을 2건씩 넘기면 사이에 새 글이 올라오고 읽은 글이 닫혀도 id가 큰 순서로 겹치거나 빠지지 않는다")
  void pagesKeepOrderForSameCreatedAt() throws Exception {
    long first = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(12));
    long second = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(12));
    long third = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(12));

    String body =
        mockMvc
            .perform(get("/api/seeker-posts").param("size", "2").session(viewer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[*].id").value(contains((int) third, (int) second)))
            .andReturn()
            .getResponse()
            .getContentAsString();
    seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, day(12));
    jdbc.update("UPDATE seeker_post SET status = 'CLOSED' WHERE id = ?", third);

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("size", "2")
                .param("cursor", JsonPath.<String>read(body, "$.nextCursor"))
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) first)))
        .andExpect(jsonPath("$.nextCursor").value((Object) null));
  }

  @Test
  @DisplayName("[SEK-02] 다음 쪽에서도 차단 관계인 회원의 글과 임시로 가려진 글은 빠진다")
  void nextPageKeepsVisibilityFilters() throws Exception {
    long visible = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(12));
    long blocked = seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, day(12));
    long blinded = seed("ACTIVE", "OPEN", 3, "47", "HARVEST", 100000, day(12));
    seed("ACTIVE", "OPEN", 4, "47", "HARVEST", 100000, day(12));
    long viewerId =
        jdbc.queryForObject("SELECT id FROM member WHERE email = 'viewer@farm.com'", Long.class);
    long adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    BlockFixture.active(jdbc, viewerId, ownerOf(blocked), adminId);
    jdbc.update("UPDATE seeker_post SET blinded_at = created_at WHERE id = ?", blinded);
    String body =
        mockMvc
            .perform(get("/api/seeker-posts").param("size", "1").session(viewer))
            .andReturn()
            .getResponse()
            .getContentAsString();

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("size", "3")
                .param("cursor", JsonPath.<String>read(body, "$.nextCursor"))
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) visible)));
  }

  static Stream<String> invalidCursors() {
    return Stream.of(
        "!!!",
        "abc",
        new CursorToken("latest", "2031-03-01T09:00", 1).encode(),
        new CursorToken("seekerLatest", "2031-03-01T09:00:00", 1).encode(),
        new CursorToken("seekerLatest", "+10000-03-01T09:00", 1).encode(),
        new CursorToken("seekerLatest", "9999-12-31T23:59:59.999999999", 1).encode(),
        new CursorToken("seekerLatest", "2031-03-01T09:00", 0).encode());
  }

  @ParameterizedTest
  @MethodSource("invalidCursors")
  @DisplayName("[SEK-02] 깨졌거나 공고 검색의 것이거나 값이 범위 밖인 커서면 400 INVALID_INPUT이고 field cursor다")
  void rejectsInvalidCursor(String cursor) throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts").param("cursor", cursor).session(viewer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("cursor"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("목록 위치가 올바르지 않습니다. 처음부터 다시 검색하세요."));
  }

  @Test
  @DisplayName("[SEK-02] 목록 쿼리는 한 페이지의 글을 먼저 고른 파생 테이블에서 시작해 회원 통계를 붙인다")
  void searchPicksPageBeforeMemberStats() {
    Map<String, Object> params = new HashMap<>();
    params.put("viewerId", 1L);
    params.put("today", TODAY);
    params.put("keyword", "사과");
    params.put("searchType", "title");
    params.put("limit", 20);
    Configuration configuration = sqlSessionFactory.getConfiguration();
    BoundSql bound =
        configuration
            .getMappedStatement("com.farmlink.seeker.mapper.SeekerPostMapper.search")
            .getBoundSql(params);
    Object[] args =
        bound.getParameterMappings().stream()
            .map(mapping -> configuration.newMetaObject(params).getValue(mapping.getProperty()))
            .toArray();
    seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(12));

    List<Map<String, Object>> plan = jdbc.queryForList("EXPLAIN " + bound.getSql(), args);

    assertThat(plan)
        .as(plan.toString())
        .anyMatch(row ->
            "PRIMARY".equals(row.get("select_type"))
                && String.valueOf(row.get("table")).startsWith("<derived"));
  }

  private static LocalDate day(int dayOfMonth) {
    return LocalDate.of(2031, 3, dayOfMonth);
  }

  private long ownerOf(long postId) {
    return jdbc.queryForObject(
        "SELECT member_id FROM seeker_post WHERE id = ?", Long.class, postId);
  }

  @Test
  @DisplayName("[SEK-02] 28·30일에 일할 수 있는 글은 availableOn=28,31로 검색하면 나오고 matchedDates는 28일이다")
  void availableOnReturnsMatchedDates() throws Exception {
    long both = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(28), day(30));
    long late = seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, day(28), day(31));
    seed("ACTIVE", "OPEN", 3, "47", "HARVEST", 100000, day(29), day(30));

    mockMvc
        .perform(
            get("/api/seeker-posts").param("availableOn", day(28) + "," + day(31)).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) late, (int) both)))
        .andExpect(
            jsonPath("$.content[0].matchedDates")
                .value(contains(day(28).toString(), day(31).toString())))
        .andExpect(jsonPath("$.content[1].matchedDates").value(contains(day(28).toString())));
  }

  @Test
  @DisplayName("[SEK-02] availableOn에 지난 날짜가 있으면 그 날짜로는 글을 찾지 않고 matchedDates에도 넣지 않는다")
  void availableOnIgnoresPastDates() throws Exception {
    LocalDate past = TODAY.minusDays(1);
    long today = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, past, TODAY);
    seed("ACTIVE", "OPEN", 2, "47", "HARVEST", 100000, past, day(28));

    mockMvc
        .perform(
            get("/api/seeker-posts")
                .param("availableOn", past.toString(), TODAY.toString())
                .session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) today)))
        .andExpect(jsonPath("$.content[0].matchedDates").value(contains(TODAY.toString())));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", ","})
  @DisplayName("[SEK-02] availableOn이 비어 있으면 조건이 없는 것과 같고 matchedDates는 null이다")
  void emptyAvailableOnIsIgnored(String value) throws Exception {
    long id = seed("ACTIVE", "OPEN", 1, "47", "HARVEST", 100000, day(28));

    mockMvc
        .perform(get("/api/seeker-posts").param("availableOn", value).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) id)))
        .andExpect(jsonPath("$.content[0].matchedDates").value(nullValue()));
  }

  @Test
  @DisplayName("[SEK-02] availableOn이 31개면 200이고 32개면 400 INVALID_INPUT이고 field availableOn이다")
  void availableOnIsLimited() throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts").param("availableOn", days(31)).session(viewer))
        .andExpect(status().isOk());
    expectAvailableOnError(days(32), "날짜는 최대 31일까지 고를 수 있습니다.");
  }

  @ParameterizedTest
  @ValueSource(strings = {"0999-12-31", "+10000-01-01"})
  @DisplayName(
      "[SEK-02] availableOn에 MySQL DATE 범위 밖 날짜가 있으면 400 INVALID_INPUT이고 field availableOn이다")
  void availableOnOutOfRangeIsRejected(String value) throws Exception {
    expectAvailableOnError(new String[] {value}, "선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.");
  }

  @Test
  @DisplayName("[SEK-02] availableOn이 32개이고 범위 밖 날짜도 있으면 오류는 개수 문구 하나다")
  void availableOnReportsCountFirst() throws Exception {
    String[] values = days(32);
    values[0] = "+10000-01-01";

    expectAvailableOnError(values, "날짜는 최대 31일까지 고를 수 있습니다.");
  }

  private void expectAvailableOnError(String[] values, String message) throws Exception {
    mockMvc
        .perform(get("/api/seeker-posts").param("availableOn", values).session(viewer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("availableOn"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));
  }

  private static String[] days(int count) {
    return TODAY.datesUntil(TODAY.plusDays(count)).map(LocalDate::toString).toArray(String[]::new);
  }

  private long seedHourly(int createdDay, int wage) {
    long id = seed("ACTIVE", "OPEN", createdDay, "47", "HARVEST", 100000, TODAY.plusDays(2));
    jdbc.update(
        "UPDATE seeker_post SET desired_wage_type = 'HOURLY', desired_wage = ? WHERE id = ?",
        wage,
        id);
    return id;
  }

  private long seed(
      String memberStatus,
      String postStatus,
      int createdDay,
      String regionCode,
      String workTypeCode,
      int wage,
      LocalDate... dates) {
    long ownerId =
        MemberFixture.insert(
            jdbc, passwordEncoder, "owner" + (++seq) + "@farm.com", "USER", memberStatus);
    return SeekerPostFixture.insert(
        jdbc,
        ownerId,
        postStatus,
        LocalDateTime.of(2031, 3, createdDay, 9, 0),
        List.of(dates),
        regionCode,
        workTypeCode,
        wage);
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
