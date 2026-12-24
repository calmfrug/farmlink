package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class JobKeywordSearchApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String KEYWORD_MESSAGE = "검색어는 50자 이하로 입력하세요.";
  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long plainPosterId;
  private long namedPosterId;
  private LocalDate workDate;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    workDate = LocalDate.now(clock).plusDays(5);
    plainPosterId = MemberFixture.insert(jdbc, encoder, "kw-plain@farm.com", "USER", "ACTIVE");
    namedPosterId = MemberFixture.insert(jdbc, encoder, "kw-named@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET name = ? WHERE id = ?", "샤인농장", namedPosterId);
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member_block");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'kw-%@farm.com'");
  }

  @Test
  @DisplayName("[JOB-03] 제목·설명·작성자 이름에 각각 샤인이 든 OPEN 공고 3건과 없는 1건이면 keyword=샤인은 3건이다")
  void keywordMatchesTitleDescriptionAndPoster() throws Exception {
    Seed seed = seedShineJobs();

    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").session(login("kw-plain@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(
                    containsInAnyOrder((int) seed.title, (int) seed.content, (int) seed.poster)));
  }

  @Test
  @DisplayName("[JOB-03] 같은 데이터에서 searchType을 title·content·poster로 주면 그 범위의 1건만 온다")
  void searchTypeNarrowsScope() throws Exception {
    Seed seed = seedShineJobs();

    onlyHit("title", seed.title);
    onlyHit("content", seed.content);
    onlyHit("poster", seed.poster);
  }

  @Test
  @DisplayName("[PRV-02] 비로그인 전체 검색은 작성자 이름만 맞는 공고를 돌려주지 않고 건수에도 넣지 않는다")
  void anonymousKeywordIgnoresPosterName() throws Exception {
    Seed seed = seedShineJobs();

    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(containsInAnyOrder((int) seed.title, (int) seed.content)));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").param("size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[PRV-02] 비로그인이 searchType=poster로 검색하면 401 UNAUTHORIZED다. 검색어가 없으면 200이다")
  void anonymousPosterSearchNeedsLogin() throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").param("searchType", "poster"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    mockMvc.perform(get("/api/jobs").param("searchType", "poster")).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[JOB-03] 설명이 없는 공고는 searchType=content 검색에 나오지 않는다")
  void contentSearchSkipsNullDescription() throws Exception {
    long noDescription = job(plainPosterId, "사과 수확 일손");

    mockMvc
        .perform(get("/api/jobs").param("keyword", "사과").param("searchType", "content"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "사과").param("searchType", "title"))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) noDescription)));
  }

  @Test
  @DisplayName("[JOB-03] 세부 작업에만 검색어가 있는 공고는 all·content 검색에 나오고 title 검색에는 나오지 않으며 건수도 맞다")
  void workDetailIsSearchedByAllAndContent() throws Exception {
    long id = job(plainPosterId, "일손 구합니다 급해요");
    jdbc.update("UPDATE job_post SET work_detail = '드론 방제' WHERE id = ?", id);

    for (String searchType : new String[] {"all", "content"}) {
      mockMvc
          .perform(get("/api/jobs").param("keyword", "드론").param("searchType", searchType))
          .andExpect(jsonPath("$.totalElements").value(1))
          .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
    }
    mockMvc
        .perform(get("/api/jobs").param("keyword", "드론").param("searchType", "title"))
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.content").isEmpty());
  }

  @Test
  @DisplayName("[JOB-03] 제목 사과 수확·설명 드론방제·세부 소 백신접종 공고를 검색어별 all·title·content로 찾으면 범위에 맞는 공고만 온다")
  void keywordMatchesEachSearchTypeScope() throws Exception {
    long titleJob = job(plainPosterId, "사과 수확");
    long contentJob = jobWith(plainPosterId, "일손 모집", "드론방제", null);
    long detailJob = jobWith(plainPosterId, "일손 모집", null, "소 백신접종");

    onlyKeywordHit("사과 수확", "all", titleJob);
    onlyKeywordHit("사과 수확", "title", titleJob);
    expectNoHit("사과 수확", "content");
    onlyKeywordHit("드론방제", "all", contentJob);
    onlyKeywordHit("드론방제", "content", contentJob);
    expectNoHit("드론방제", "title");
    onlyKeywordHit("백신접종", "all", detailJob);
    onlyKeywordHit("백신접종", "content", detailJob);
    expectNoHit("백신접종", "title");
  }

  @Test
  @DisplayName("[JOB-03] 설명에 사과밭만 있는 공고와 사과 과밭이 든 공고에서 keyword=사과밭은 사과밭 공고만 온다")
  void keywordMatchesLiteralCharacters() throws Exception {
    long orchard = jobWith(plainPosterId, "일손 모집", "사과밭", null);
    jobWith(plainPosterId, "일손 모집", "사과 과밭", null);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "사과밭"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) orchard)));
  }

  @Test
  @DisplayName("[JOB-03] 설명에 SmartFarm이 든 공고는 keyword=smartfarm으로 LIKE 검색되어 대소문자를 가리지 않고 나온다")
  void englishKeywordFallsBackToLikeCaseInsensitive() throws Exception {
    long id = jobWith(plainPosterId, "일손 모집", "SmartFarm", null);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "smartfarm"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
  }

  @Test
  @DisplayName("[JOB-03] 제목에 to do와 in field가 든 공고는 keyword=to·in으로 LIKE 검색되어 나온다")
  void shortEnglishKeywordsFallBackToLike() throws Exception {
    long toJob = job(plainPosterId, "to do");
    long inJob = job(plainPosterId, "in field");

    mockMvc
        .perform(get("/api/jobs").param("keyword", "to"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) toJob)));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "in"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) inJob)));
  }

  @Test
  @DisplayName(
      "[JOB-03] 작성자 이름 김농장인 공고와 제목에 김농장이 든 공고를 keyword=김농장으로 all·poster 검색하면 all은 맞는 공고를 중복 없이, poster는 작성자가 같은 공고만 돌려주고 totalElements도 같다")
  void posterNameMatchesDoNotDuplicate() throws Exception {
    long kimPoster = MemberFixture.insert(jdbc, encoder, "kw-kim@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET name = ? WHERE id = ?", "김농장", kimPoster);
    long titleOnly = job(plainPosterId, "김농장 일손");
    long posterOnly = job(kimPoster, "일손 모집");
    long both = job(kimPoster, "김농장 수확");

    mockMvc
        .perform(get("/api/jobs").param("keyword", "김농장").session(login("kw-plain@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(containsInAnyOrder((int) titleOnly, (int) posterOnly, (int) both)));
    mockMvc
        .perform(
            get("/api/jobs")
                .param("keyword", "김농장")
                .param("searchType", "poster")
                .session(login("kw-plain@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(
            jsonPath("$.content[*].id").value(containsInAnyOrder((int) posterOnly, (int) both)));
  }

  @Test
  @DisplayName("[JOB-03] 설명에 소 백신이 든 공고는 keyword=소와 keyword=소 백신으로 LIKE 검색되어 나온다")
  void oneCharWordFallsBackToLike() throws Exception {
    long id = jobWith(plainPosterId, "일손 모집", "소 백신", null);

    for (String keyword : new String[] {"소", "소 백신"}) {
      mockMvc
          .perform(get("/api/jobs").param("keyword", keyword))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalElements").value(1))
          .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
    }
  }

  @Test
  @DisplayName("[JOB-03] keyword=100%·a_b·\"사과\"는 %·_·따옴표를 글자로 찾아 제목에 그 글자가 있는 공고만 온다")
  void percentUnderscoreAndQuoteAreLiteral() throws Exception {
    long percent = job(plainPosterId, "100%");
    job(plainPosterId, "100개");
    long underscore = job(plainPosterId, "a_b");
    job(plainPosterId, "axb");
    long quoted = job(plainPosterId, "\"사과\"");
    job(plainPosterId, "사과");

    mockMvc
        .perform(get("/api/jobs").param("keyword", "100%"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) percent)));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "a_b"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) underscore)));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "\"사과\""))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) quoted)));
  }

  @Test
  @DisplayName("[JOB-03] 품목이 FRUIT인 공고와 LIVESTOCK인 공고에서 cropCode=LIVESTOCK이면 축산 공고만 온다")
  void cropCodeFilterMatchesLivestock() throws Exception {
    long fruit = job(plainPosterId, "과수 일손 구합니다");
    long livestock = job(plainPosterId, "축산 일손 구합니다");
    jdbc.update("UPDATE job_post SET crop_code = 'LIVESTOCK' WHERE id = ?", livestock);

    mockMvc
        .perform(get("/api/jobs").param("cropCode", "LIVESTOCK"))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) livestock)));
  }

  @Test
  @DisplayName("[JOB-03] 검색어에 맞지만 지역이 다른 공고는 keyword와 regionCode를 함께 주면 나오지 않고 건수도 맞다")
  void keywordCombinesWithRegionCode() throws Exception {
    long gyeongbuk = job(plainPosterId, "샤인머스캣 수확");
    long seoul = job(plainPosterId, "샤인머스캣 선별");
    jdbc.update("UPDATE job_post SET region_code = '11' WHERE id = ?", seoul);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").param("regionCode", "47"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) gyeongbuk)));
  }

  @Test
  @DisplayName("[JOB-03] 제목에 100%가 든 공고와 100만 든 공고에서 keyword=100%는 앞의 것만 온다")
  void percentIsLiteral() throws Exception {
    long percent = job(plainPosterId, "일당 100% 지급");
    job(plainPosterId, "일당 100 지급");
    long underscore = job(plainPosterId, "A_B 농장");
    job(plainPosterId, "AxB 농장");

    mockMvc
        .perform(get("/api/jobs").param("keyword", "100%"))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) percent)));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "A_B"))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) underscore)));
  }

  @Test
  @DisplayName("[JOB-03] keyword가 공백뿐이면 조건 없이 전체 OPEN 목록이고 앞뒤 공백은 지우고 찾는다")
  void blankKeywordMeansNoCondition() throws Exception {
    seedShineJobs();

    mockMvc
        .perform(get("/api/jobs").param("keyword", "   "))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(4));
    mockMvc
        .perform(get("/api/jobs").param("keyword", " 샤인 ").session(login("kw-plain@farm.com")))
        .andExpect(jsonPath("$.totalElements").value(3));
  }

  @Test
  @DisplayName("[JOB-03] 공백을 지우고 51자인 keyword면 400 INVALID_INPUT이고 field keyword다")
  void keywordTooLong() throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("keyword", " " + "가".repeat(51) + " "))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("keyword"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(KEYWORD_MESSAGE));
    mockMvc
        .perform(get("/api/jobs").param("keyword", " " + "가".repeat(50) + " "))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("[JOB-03] searchType=writer면 400 INVALID_INPUT이고 field searchType이다")
  void searchTypeOutsideAllowList() throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").param("searchType", "writer"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("searchType"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(TYPE_MISMATCH));
  }

  @Test
  @DisplayName("[JOB-03] 정지된 구인자와 차단 관계 구인자의 공고가 검색어에 맞아도 결과에 없다")
  void suspendedAndBlockedPostersAreHidden() throws Exception {
    long visible = job(plainPosterId, "샤인머스캣 수확");
    long suspended = MemberFixture.insert(jdbc, encoder, "kw-susp@farm.com", "USER", "SUSPENDED");
    long blocked = MemberFixture.insert(jdbc, encoder, "kw-blocked@farm.com", "USER", "ACTIVE");
    long viewer = MemberFixture.insert(jdbc, encoder, "kw-viewer@farm.com", "USER", "ACTIVE");
    long admin = MemberFixture.insert(jdbc, encoder, "kw-admin@farm.com", "ADMIN", "ACTIVE");
    job(suspended, "샤인머스캣 선별");
    job(blocked, "샤인머스캣 포장");
    BlockFixture.active(jdbc, viewer, blocked, admin);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인").session(login("kw-viewer@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) visible)));
    mockMvc
        .perform(get("/api/jobs").param("keyword", "샤인"))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[JOB-03] 검색어와 지역·품목·작업 종류·기간·최소 일당을 함께 주면 모두 만족하는 OPEN 공고만 나오고 정렬과 페이징이 같다")
  void keywordCombinesWithFiltersSortingAndPaging() throws Exception {
    long highWage = jobWith(plainPosterId, "사과 수확", "사과밭", null);
    jdbc.update(
        "UPDATE job_post SET daily_wage = 200000, first_work_date = ?, last_work_date = ?"
            + " WHERE id = ?",
        workDate.plusDays(4),
        workDate.plusDays(4),
        highWage);
    long midWage = jobWith(plainPosterId, "사과 수확", "사과밭", null);
    jdbc.update(
        "UPDATE job_post SET daily_wage = 150000, first_work_date = ?, last_work_date = ?"
            + " WHERE id = ?",
        workDate.plusDays(2),
        workDate.plusDays(2),
        midWage);
    long lowWage = jobWith(plainPosterId, "사과 수확", "사과밭", null);
    jdbc.update(
        "UPDATE job_post SET daily_wage = 100000, first_work_date = ?, last_work_date = ?"
            + " WHERE id = ?",
        workDate.plusDays(3),
        workDate.plusDays(3),
        lowWage);
    long otherRegion = jobWith(plainPosterId, "사과 수확", "사과밭", null);
    jdbc.update(
        "UPDATE job_post SET region_code = '11', first_work_date = ?, last_work_date = ? WHERE id = ?",
        workDate.plusDays(3),
        workDate.plusDays(3),
        otherRegion);
    long otherWorkType = jobWith(plainPosterId, "사과 수확", "사과밭", null);
    jdbc.update(
        "UPDATE job_post SET work_type_code = 'PRUNING', first_work_date = ?, last_work_date = ? WHERE id = ?",
        workDate.plusDays(3),
        workDate.plusDays(3),
        otherWorkType);
    for (String mismatch : List.of("crop_code = 'LIVESTOCK'", "daily_wage = 99999")) {
      long other = jobWith(plainPosterId, "사과 수확", "사과밭", null);
      jdbc.update(
          "UPDATE job_post SET first_work_date = ?, last_work_date = ?, "
              + mismatch
              + " WHERE id = ?",
          workDate.plusDays(3),
          workDate.plusDays(3),
          other);
    }
    long otherDate = jobWith(plainPosterId, "사과 수확", "사과밭", null);
    jdbc.update(
        "UPDATE job_post SET first_work_date = ?, last_work_date = ? WHERE id = ?",
        workDate.plusDays(10),
        workDate.plusDays(11),
        otherDate);

    String firstPage =
        mockMvc
            .perform(
                get("/api/jobs")
                    .param("keyword", "사과 수확")
                    .param("regionCode", "47")
                    .param("cropCode", "FRUIT")
                    .param("workTypeCode", "HARVEST")
                    .param("dateFrom", workDate.plusDays(2).toString())
                    .param("dateTo", workDate.plusDays(4).toString())
                    .param("minWage", "100000")
                    .param("sort", "wageDesc")
                    .param("size", "2"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(3))
            .andExpect(jsonPath("$.content[*].id").value(contains((int) highWage, (int) midWage)))
            .andReturn()
            .getResponse()
            .getContentAsString();
    mockMvc
        .perform(
            get("/api/jobs")
                .param("keyword", "사과 수확")
                .param("regionCode", "47")
                .param("cropCode", "FRUIT")
                .param("workTypeCode", "HARVEST")
                .param("dateFrom", workDate.plusDays(2).toString())
                .param("dateTo", workDate.plusDays(4).toString())
                .param("minWage", "100000")
                .param("sort", "wageDesc")
                .param("size", "2")
                .param("cursor", JsonPath.<String>read(firstPage, "$.nextCursor")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value((Object) null))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) lowWage)));
    mockMvc
        .perform(
            get("/api/jobs")
                .param("keyword", "사과 수확")
                .param("regionCode", "47")
                .param("cropCode", "FRUIT")
                .param("workTypeCode", "HARVEST")
                .param("dateFrom", workDate.plusDays(2).toString())
                .param("dateTo", workDate.plusDays(4).toString())
                .param("minWage", "100000")
                .param("sort", "workDateAsc"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[*].id")
                .value(contains((int) midWage, (int) lowWage, (int) highWage)));
  }

  @Test
  @DisplayName(
      "[JOB-03] 검색어가 제목으로 맞는 글과 작성자 이름으로 맞는 글 모두에서 HIDDEN·blinded·정지 구인자·차단 관계 구인자의 공고를 뺀다")
  void keywordMatchesExcludeFilteredJobs() throws Exception {
    long visibleByTitle = job(plainPosterId, "사과 수확");
    long namePoster = MemberFixture.insert(jdbc, encoder, "kw-name@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET name = ? WHERE id = ?", "사과농장", namePoster);
    long visibleByName = job(namePoster, "일손 모집");

    long hiddenByTitle = job(plainPosterId, "사과 선별");
    jdbc.update(
        "UPDATE job_post SET status = 'HIDDEN', hidden_reason = '사유' WHERE id = ?", hiddenByTitle);
    long hiddenByName = job(namePoster, "일손 모집");
    jdbc.update(
        "UPDATE job_post SET status = 'HIDDEN', hidden_reason = '사유' WHERE id = ?", hiddenByName);

    long blindedByTitle = job(plainPosterId, "사과 포장");
    jdbc.update("UPDATE job_post SET blinded_at = NOW() WHERE id = ?", blindedByTitle);
    long blindedByName = job(namePoster, "일손 모집");
    jdbc.update("UPDATE job_post SET blinded_at = NOW() WHERE id = ?", blindedByName);

    long suspendedByTitlePoster =
        MemberFixture.insert(jdbc, encoder, "kw-susp2@farm.com", "USER", "SUSPENDED");
    job(suspendedByTitlePoster, "사과 정선");
    long suspendedByNamePoster =
        MemberFixture.insert(jdbc, encoder, "kw-susp3@farm.com", "USER", "SUSPENDED");
    jdbc.update("UPDATE member SET name = ? WHERE id = ?", "사과밭", suspendedByNamePoster);
    job(suspendedByNamePoster, "일손 모집");

    long viewer = MemberFixture.insert(jdbc, encoder, "kw-viewer2@farm.com", "USER", "ACTIVE");
    long admin = MemberFixture.insert(jdbc, encoder, "kw-admin2@farm.com", "ADMIN", "ACTIVE");
    long blockedByTitlePoster =
        MemberFixture.insert(jdbc, encoder, "kw-blocked2@farm.com", "USER", "ACTIVE");
    job(blockedByTitlePoster, "사과 출하");
    BlockFixture.active(jdbc, viewer, blockedByTitlePoster, admin);
    long blockedByNamePoster =
        MemberFixture.insert(jdbc, encoder, "kw-blocked3@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET name = ? WHERE id = ?", "사과원", blockedByNamePoster);
    job(blockedByNamePoster, "일손 모집");
    BlockFixture.active(jdbc, viewer, blockedByNamePoster, admin);

    mockMvc
        .perform(get("/api/jobs").param("keyword", "사과").session(login("kw-viewer2@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(containsInAnyOrder((int) visibleByTitle, (int) visibleByName)));
  }

  private void onlyHit(String searchType, long expectedId) throws Exception {
    mockMvc
        .perform(
            get("/api/jobs")
                .param("keyword", "샤인")
                .param("searchType", searchType)
                .session(login("kw-plain@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) expectedId)));
  }

  private void onlyKeywordHit(String keyword, String searchType, long expectedId) throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("keyword", keyword).param("searchType", searchType))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) expectedId)));
  }

  private void expectNoHit(String keyword, String searchType) throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("keyword", keyword).param("searchType", searchType))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.content").isEmpty());
  }

  private record Seed(long title, long content, long poster, long none) {}

  private Seed seedShineJobs() {
    long title = job(plainPosterId, "샤인머스캣 수확");
    long content = job(plainPosterId, "포도 수확 일손");
    jdbc.update("UPDATE job_post SET description = ? WHERE id = ?", "샤인 품종입니다.", content);
    long poster = job(namedPosterId, "포도 선별 일손");
    long none = job(plainPosterId, "사과 수확 일손");
    return new Seed(title, content, poster, none);
  }

  private long job(long posterId, String title) {
    long id =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    jdbc.update("UPDATE job_post SET title = ? WHERE id = ?", title, id);
    return id;
  }

  private long jobWith(long posterId, String title, String description, String workDetail) {
    long id = job(posterId, title);
    jdbc.update(
        "UPDATE job_post SET description = ?, work_detail = ? WHERE id = ?",
        description,
        workDetail,
        id);
    return id;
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
