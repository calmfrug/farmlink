package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.service.PasswordAttemptLimiter;
import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.PasswordAttempts;
import java.time.LocalDateTime;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AdminMemberSearchApiTest extends IntegrationTestBase {

  private static final String LIST = "/api/admin/members";
  private static final String ADMIN_EMAIL = "admin@farm.com";
  private static final String SIZE_MESSAGE = "페이지 크기는 1~100 사이로 입력하세요.";
  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PasswordAttemptLimiter attemptLimiter;

  private MockHttpSession admin;
  private long adminId;

  @BeforeEach
  void loginAdmin() throws Exception {
    adminId = MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    admin = login(ADMIN_EMAIL);
  }

  @AfterEach
  void clearAttempts() {
    attemptLimiter.clear("kim@farm.com", null);
  }

  @Test
  @DisplayName("[MEM-06] 이름 일부를 keyword로 검색하면 그 이름을 가진 회원만 온다")
  void keywordMatchesName() throws Exception {
    long kim = member("a@farm.com", "최가을", "USER", "ACTIVE", "SPROUT");
    member("b@farm.com", "정여름", "USER", "ACTIVE", "SPROUT");
    member("c@farm.com", "한겨울", "USER", "ACTIVE", "SPROUT");

    search("keyword=가을")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) kim)))
        .andExpect(jsonPath("$.totalElements").value(1));
  }

  @Test
  @DisplayName("[MEM-06] 이메일 일부를 keyword로 검색하면 그 이메일을 가진 회원만 온다")
  void keywordMatchesEmail() throws Exception {
    member("kim@farm.com", "김농부", "USER", "ACTIVE", "SPROUT");
    long lee = member("lee@field.com", "이농부", "USER", "ACTIVE", "SPROUT");
    member("park@farm.com", "박일꾼", "USER", "ACTIVE", "SPROUT");

    search("keyword=field")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) lee)));
  }

  @Test
  @DisplayName("[MEM-06] status=SUSPENDED로 검색하면 SUSPENDED 회원만 온다")
  void filterByStatus() throws Exception {
    member("a@farm.com", "가", "USER", "ACTIVE", "SPROUT");
    long suspended = member("b@farm.com", "나", "USER", "SUSPENDED", "SPROUT");
    member("c@farm.com", "다", "USER", "WITHDRAWN", "SPROUT");

    search("status=SUSPENDED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) suspended)));
  }

  @Test
  @DisplayName("[MEM-06] gradeCode=SPROUT로 검색하면 SPROUT 회원만 온다")
  void filterByGrade() throws Exception {
    long sprout = member("a@farm.com", "가", "USER", "ACTIVE", "SPROUT");
    member("b@farm.com", "나", "USER", "ACTIVE", "GOOD");
    member("c@farm.com", "다", "USER", "ACTIVE", "BEST");

    search("gradeCode=SPROUT")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) sprout)))
        .andExpect(jsonPath("$.content[0].gradeName").value("새싹"));
  }

  @Test
  @DisplayName("[MEM-06] 비었거나 공백뿐인 gradeCode, status, memberType은 값 없음이라 조건 없이 모두 온다")
  void blankFiltersAreIgnored() throws Exception {
    member("a@farm.com", "가", "USER", "ACTIVE", "SPROUT");
    member("b@farm.com", "나", "USER", "SUSPENDED", "GOOD");
    member("c@farm.com", "다", "ADMIN", "ACTIVE", "BEST");

    for (String blank : new String[] {"", " "}) {
      search("gradeCode=" + blank)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalElements").value(4));
      search("status=" + blank)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalElements").value(4));
      search("memberType=" + blank)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalElements").value(4));
    }
  }

  @Test
  @DisplayName("[MEM-06] memberType=ADMIN으로 검색하면 ADMIN만 온다")
  void filterByMemberType() throws Exception {
    member("a@farm.com", "가", "USER", "ACTIVE", "SPROUT");

    search("memberType=ADMIN")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) adminId)));
  }

  @Test
  @DisplayName("[MEM-06] 여러 조건을 함께 주면 모든 조건을 만족하는 회원만 온다")
  void conditionsAreAnded() throws Exception {
    member("kim1@farm.com", "김농부", "USER", "ACTIVE", "SPROUT");
    long target = member("kim2@farm.com", "김농부", "USER", "SUSPENDED", "GOOD");
    member("kim3@farm.com", "김농부", "USER", "SUSPENDED", "SPROUT");
    member("lee@farm.com", "이농부", "USER", "SUSPENDED", "GOOD");

    search("keyword=김", "status=SUSPENDED", "gradeCode=GOOD", "memberType=USER")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) target)));
  }

  @Test
  @DisplayName("[MEM-06] 첫 쪽이 가득 차면 회원 검색 건수는 모든 검색 조건을 함께 적용한 수다")
  void searchCountAppliesAllConditions() throws Exception {
    member("kim1@farm.com", "김농부1", "USER", "ACTIVE", "SPROUT");
    member("kim2@farm.com", "김농부2", "USER", "ACTIVE", "SPROUT");
    member("park@farm.com", "박농부", "USER", "ACTIVE", "SPROUT");
    member("kim3@farm.com", "김농부3", "USER", "SUSPENDED", "SPROUT");
    member("kim4@farm.com", "김농부4", "USER", "ACTIVE", "GOOD");
    long adminTypeOnly = member("kim5@farm.com", "김농부5", "ADMIN", "ACTIVE", null);
    jdbc.update("UPDATE member SET grade_code = 'SPROUT' WHERE id = ?", adminTypeOnly);
    long resetRequested = member("kim6@farm.com", "김농부6", "USER", "ACTIVE", "SPROUT");
    jdbc.update(
        "UPDATE member SET password_reset_requested_at = NOW() WHERE id = ?", resetRequested);

    search(
            "keyword=김",
            "status=ACTIVE",
            "gradeCode=SPROUT",
            "memberType=USER",
            "resetRequested=false",
            "size=1")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[MEM-06] 회원 25명에 size 10, page 2이면 content 5건, totalElements 25, totalPages 3이다")
  void paging() throws Exception {
    for (int i = 0; i < 24; i++) {
      member("m" + i + "@farm.com", "회원" + i, "USER", "ACTIVE", "SPROUT");
    }

    search("size=10", "page=2")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(5)))
        .andExpect(jsonPath("$.totalElements").value(25))
        .andExpect(jsonPath("$.totalPages").value(3))
        .andExpect(jsonPath("$.page").value(2))
        .andExpect(jsonPath("$.content[4].id").value(adminId));
  }

  @Test
  @DisplayName("[MEM-06] 조건 없이 검색하면 id 내림차순이다")
  void orderedByIdDesc() throws Exception {
    long a = member("a@farm.com", "가", "USER", "ACTIVE", "SPROUT");
    long b = member("b@farm.com", "나", "USER", "ACTIVE", "SPROUT");

    search()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) b, (int) a, (int) adminId)));
  }

  @Test
  @DisplayName("[MEM-06] 조건에 맞는 회원이 없으면 content 빈 배열, totalElements 0, totalPages 0이다")
  void emptyResult() throws Exception {
    search("keyword=없는회원")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", empty()))
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.totalPages").value(0));
  }

  @Test
  @DisplayName("[MEM-06] keyword ' KIM@farm '은 앞뒤 공백과 대소문자와 무관하게 kim@farm.com 회원을 찾는다")
  void keywordTrimmedAndLowercased() throws Exception {
    long kim = member("kim@farm.com", "김농부", "USER", "ACTIVE", "SPROUT");
    member("lee@farm.com", "이농부", "USER", "ACTIVE", "SPROUT");

    search("keyword= KIM@farm ")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) kim)));
  }

  @Test
  @DisplayName("[MEM-06] 이름 keyword는 대소문자와 무관하게 일치한다")
  void keywordMatchesNameIgnoringCase() throws Exception {
    long john = member("a@farm.com", "John", "USER", "ACTIVE", "SPROUT");
    member("b@farm.com", "Jane", "USER", "ACTIVE", "SPROUT");

    for (String keyword : new String[] {"john", "JOHN", "oHn"}) {
      search("keyword=" + keyword)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.content[*].id").value(contains((int) john)));
    }
  }

  @Test
  @DisplayName("[MEM-06] 이름 keyword는 이메일용 소문자 변환을 거치지 않아 İ가 든 이름을 입력 그대로 찾는다")
  void keywordForNameIsNotLowercased() throws Exception {
    long ince = member("a@farm.com", "İnce", "USER", "ACTIVE", "SPROUT");
    member("b@farm.com", "Jane", "USER", "ACTIVE", "SPROUT");

    search("keyword= İnce ")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) ince)))
        .andExpect(jsonPath("$.totalElements").value(1));
  }

  @Test
  @DisplayName("[MEM-06] 목록의 regionName은 사용 안 함 코드와 그룹이어도 온다")
  void listRegionNameIncludesInactiveCode() throws Exception {
    long id = member("a@farm.com", "가", "USER", "ACTIVE", "SPROUT");
    jdbc.update("UPDATE member SET region_code = '46' WHERE id = ?", id);
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '46'");
    jdbc.update("UPDATE common_code_group SET use_yn = 'N' WHERE group_code = 'REGION'");

    search()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].regionName").value("전남"))
        .andExpect(jsonPath("$.content[1].regionName").value(nullValue()))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[MEM-06] keyword의 _는 문자 그대로만 일치하고 한 글자 와일드카드가 아니다")
  void keywordUnderscoreIsLiteral() throws Exception {
    long literal = member("a_b@farm.com", "가", "USER", "ACTIVE", "SPROUT");
    member("axb@farm.com", "나", "USER", "ACTIVE", "SPROUT");

    search("keyword=a_b")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) literal)))
        .andExpect(jsonPath("$.totalElements").value(1));
  }

  @Test
  @DisplayName("[MEM-06] keyword %는 %를 포함한 회원만 찾고 전체를 돌려주지 않는다")
  void keywordPercentIsLiteral() throws Exception {
    long literal = member("a@farm.com", "100%농부", "USER", "ACTIVE", "SPROUT");
    member("b@farm.com", "나", "USER", "ACTIVE", "SPROUT");

    search("keyword=%")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) literal)))
        .andExpect(jsonPath("$.totalElements").value(1));
  }

  @Test
  @DisplayName("[MEM-06] keyword 끝의 역슬래시는 문자 그대로 일치한다")
  void keywordBackslashIsLiteral() throws Exception {
    long literal = member("a@farm.com", "kim\\농부", "USER", "ACTIVE", "SPROUT");
    member("kim@farm.com", "나", "USER", "ACTIVE", "SPROUT");

    search("keyword=kim\\")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) literal)))
        .andExpect(jsonPath("$.totalElements").value(1));
  }

  @Test
  @DisplayName("[MEM-06] size 0 또는 101이면 400 INVALID_INPUT이고 field는 size다")
  void sizeOutOfRange() throws Exception {
    for (String size : new String[] {"0", "101"}) {
      search("size=" + size)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("size"))
          .andExpect(jsonPath("$.fieldErrors[0].message").value(SIZE_MESSAGE));
    }
  }

  @Test
  @DisplayName("[MEM-06] 검색 결과 항목은 activity가 null이고 password가 없다")
  void listItemHasNoActivityNorPassword() throws Exception {
    member("a@farm.com", "가", "USER", "ACTIVE", "SPROUT");

    search()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].activity").value(nullValue()))
        .andExpect(jsonPath("$.content[0].password").doesNotExist())
        .andExpect(jsonPath("$.content[0].email").exists());
  }

  @Test
  @DisplayName("[MEM-06] 없는 status 값으로 검색하면 400 INVALID_INPUT이고 field는 status다")
  void unknownStatus() throws Exception {
    search("status=BANNED")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("status"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(TYPE_MISMATCH));
  }

  @Test
  @DisplayName(
      "[MEM-06] 한 IP에서 로그인이 잠긴 회원을 상세 조회하면 loginLockedUntil이 있고 loginFailCount는 다른 IP의 실패 수다")
  void detailOfLoginLockedUser() throws Exception {
    long id = member("kim@farm.com", "김농부", "USER", "ACTIVE", "SPROUT");
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      attemptLimiter.record(Kind.LOGIN, "kim@farm.com", "10.0.0.1", false);
    }
    attemptLimiter.record(Kind.LOGIN, "kim@farm.com", "10.0.0.2", false);

    mockMvc
        .perform(sameOrigin(get(LIST + "/" + id)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.loginFailCount").value(1))
        .andExpect(jsonPath("$.loginLockedUntil").isNotEmpty());
  }

  @Test
  @DisplayName(
      "[MEM-13] 인증번호를 틀린 관리자를 상세 조회하면 otpFailCount가 있고, 5회 틀려 잠기면 0과 otpLockedUntil이며 로그인 잠금 값은 그대로다")
  void detailOfOtpLockedAdmin() throws Exception {
    long id = member("ops@farm.com", "운영담당", "ADMIN", "ACTIVE", null);
    String subject = String.valueOf(id);
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES - 1; i++) {
      attemptLimiter.record(Kind.OTP, subject, null, false);
    }

    mockMvc
        .perform(sameOrigin(get(LIST + "/" + id)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.otpFailCount").value(PasswordAttempts.MAX_FAILURES - 1))
        .andExpect(jsonPath("$.otpLockedUntil").value(nullValue()));

    attemptLimiter.record(Kind.OTP, subject, null, false);

    mockMvc
        .perform(sameOrigin(get(LIST + "/" + id)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.otpFailCount").value(0))
        .andExpect(jsonPath("$.otpLockedUntil").isNotEmpty())
        .andExpect(jsonPath("$.loginFailCount").value(0))
        .andExpect(jsonPath("$.loginLockedUntil").value(nullValue()));
    attemptLimiter.clear("ops@farm.com", id);
  }

  @Test
  @DisplayName("[MEM-06] USER 회원을 상세 조회하면 MemberMe 필드와 관리자 필드, 모두 0인 activity가 온다")
  void detailOfUser() throws Exception {
    long id = member("kim@farm.com", "김농부", "USER", "ACTIVE", "SPROUT");
    jdbc.update("UPDATE member SET region_code = '46' WHERE id = ?", id);
    attemptLimiter.record(Kind.LOGIN, "kim@farm.com", "10.0.0.1", false);
    attemptLimiter.record(Kind.LOGIN, "kim@farm.com", "10.0.0.1", false);
    attemptLimiter.record(Kind.LOGIN, "kim@farm.com", "10.0.0.2", false);

    mockMvc
        .perform(sameOrigin(get(LIST + "/" + id)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.email").value("kim@farm.com"))
        .andExpect(jsonPath("$.name").value("김농부"))
        .andExpect(jsonPath("$.phone").value("010-0000-0000"))
        .andExpect(jsonPath("$.regionCode").value("46"))
        .andExpect(jsonPath("$.regionName").exists())
        .andExpect(jsonPath("$.memberType").value("USER"))
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.gradeCode").value("SPROUT"))
        .andExpect(jsonPath("$.gradeName").value("새싹"))
        .andExpect(jsonPath("$.createdAt").exists())
        .andExpect(jsonPath("$.password").doesNotExist())
        .andExpect(jsonPath("$.withdrawnAt").value(nullValue()))
        .andExpect(jsonPath("$.loginFailCount").value(2))
        .andExpect(jsonPath("$.loginLockedUntil").value(nullValue()))
        .andExpect(jsonPath("$.activity.postedCount").value(0))
        .andExpect(jsonPath("$.activity.openPostCount").value(0))
        .andExpect(jsonPath("$.activity.completedAsPoster").value(0))
        .andExpect(jsonPath("$.activity.unpaidSettlementAsPosterCount").value(0))
        .andExpect(jsonPath("$.activity.unpaidSettlementAsPosterAmount").value(0))
        .andExpect(jsonPath("$.activity.appliedCount").value(0))
        .andExpect(jsonPath("$.activity.acceptedWorkCount").value(0))
        .andExpect(jsonPath("$.activity.completedAsWorker").value(0))
        .andExpect(jsonPath("$.activity.unpaidSettlementAsWorkerCount").value(0))
        .andExpect(jsonPath("$.activity.unpaidSettlementAsWorkerAmount").value(0))
        .andExpect(jsonPath("$.activity.noShowDays90d").value(0))
        .andExpect(jsonPath("$.activity.avgRating").value(nullValue()))
        .andExpect(jsonPath("$.activity.reviewCount").value(0))
        .andExpect(jsonPath("$.activity.reportsReceivedCount").value(0))
        .andExpect(jsonPath("$.activity.reportsFiledCount").value(0))
        .andExpect(jsonPath("$.activity.activeBlockCount").value(0));
  }

  @Test
  @DisplayName("[MEM-06] WITHDRAWN 회원을 상세 조회하면 withdrawnAt이 채워져 있다")
  void detailOfWithdrawn() throws Exception {
    long id = member("withdrawn_9@deleted.local", "탈퇴회원", "USER", "WITHDRAWN", "SPROUT");
    jdbc.update(
        "UPDATE member SET withdrawn_at = ? WHERE id = ?",
        LocalDateTime.of(2026, 12, 2, 10, 0),
        id);

    mockMvc
        .perform(sameOrigin(get(LIST + "/" + id)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("WITHDRAWN"))
        .andExpect(jsonPath("$.withdrawnAt").value("2026-12-02T10:00:00+09:00"));
  }

  @Test
  @DisplayName("[MEM-06] 없는 id를 상세 조회하면 404 NOT_FOUND다")
  void detailNotFound() throws Exception {
    mockMvc
        .perform(sameOrigin(get(LIST + "/999999")).session(admin))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[MEM-06] 로그인한 USER가 검색 또는 상세 조회하면 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    long id = MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");
    MockHttpSession user = login("user@farm.com");

    mockMvc
        .perform(get(LIST).session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(sameOrigin(get(LIST + "/" + id)).session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[MEM-06] 비로그인이 검색하면 401 UNAUTHORIZED다")
  void anonymousIsUnauthorized() throws Exception {
    mockMvc
        .perform(get(LIST))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private ResultActions search(String... params) throws Exception {
    var request = get(LIST).session(admin);
    for (String param : params) {
      int eq = param.indexOf('=');
      request.param(param.substring(0, eq), param.substring(eq + 1));
    }
    return mockMvc.perform(request);
  }

  @Test
  @DisplayName(
      "[APP-01] APPLIED 2건과 CANCELED 1건, REJECTED 1건 지원을 가진 회원을 상세 조회하면 appliedCount 4, acceptedWorkCount 0이다")
  void activityCountsAllApplications() throws Exception {
    long poster = member("poster@farm.com", "구인자", "USER", "ACTIVE", "SPROUT");
    long worker = member("worker@farm.com", "작업자", "USER", "ACTIVE", "SPROUT");
    for (String status : new String[] {"APPLIED", "APPLIED", "CANCELED", "REJECTED"}) {
      long job = JobFixture.insert(jdbc, poster, "OPEN");
      ApplicationFixture.insert(jdbc, job, worker, status);
    }

    mockMvc
        .perform(sameOrigin(get(LIST + "/" + worker)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.appliedCount").value(4))
        .andExpect(jsonPath("$.activity.acceptedWorkCount").value(0));
  }

  @Test
  @DisplayName("[APP-01] ACCEPTED 지원 1건을 가진 회원을 상세 조회하면 acceptedWorkCount가 1이다")
  void activityCountsAcceptedWork() throws Exception {
    long poster = member("poster@farm.com", "구인자", "USER", "ACTIVE", "SPROUT");
    long worker = member("worker@farm.com", "작업자", "USER", "ACTIVE", "SPROUT");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");

    mockMvc
        .perform(sameOrigin(get(LIST + "/" + worker)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.appliedCount").value(1))
        .andExpect(jsonPath("$.activity.acceptedWorkCount").value(1));
  }

  private long member(String email, String name, String type, String status, String grade) {
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES (?, 'x', ?, '010-0000-0000', ?, ?, ?, ?, ?)",
        email,
        name,
        type,
        status,
        "ADMIN".equals(type) ? null : grade,
        LocalDateTime.of(2026, 12, 1, 9, 0),
        LocalDateTime.of(2026, 12, 1, 9, 0));
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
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
