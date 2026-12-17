package com.farmlink.member;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.FarmlinkApplication;
import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.member.service.DemoSeeder;
import com.farmlink.support.IntegrationTestBase;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

class DemoSeederTest {

  private static final String DEMO_PASSWORD = "FakeDemo1234!";
  private static final String PRIVACY_KEY = "MDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDA=";
  private static final String ADMIN_EMAIL = "fake-admin@farm.com";
  private static final String NON_KST_SESSION = "&sessionVariables=time_zone='%2B14:00'";
  private static final List<String> SEED_EMAILS =
      List.of(
          "poster1@demo.local",
          "poster2@demo.local",
          "poster3@demo.local",
          "worker1@demo.local",
          "worker2@demo.local",
          "worker3@demo.local",
          "worker4@demo.local",
          "worker5@demo.local");

  private static final String EVENT_TIMES =
      String.join(
          " UNION ALL ",
          "SELECT created_at AS t FROM job_post",
          "SELECT updated_at FROM job_post",
          "SELECT completed_at FROM job_post",
          "SELECT applied_at FROM job_application",
          "SELECT decided_at FROM job_application",
          "SELECT accepted_at FROM job_application",
          "SELECT canceled_at FROM job_application",
          "SELECT finished_at FROM job_application",
          "SELECT checked_at FROM work_schedule",
          "SELECT created_at FROM settlement",
          "SELECT paid_at FROM settlement",
          "SELECT created_at FROM review",
          "SELECT created_at FROM report",
          "SELECT processed_at FROM report",
          "SELECT created_at FROM member_block",
          "SELECT created_at FROM grade_history",
          "SELECT created_at FROM member_history",
          "SELECT created_at FROM job_question",
          "SELECT answered_at FROM job_question",
          "SELECT created_at FROM notification",
          "SELECT read_at FROM notification",
          "SELECT created_at FROM seeker_post",
          "SELECT updated_at FROM seeker_post",
          "SELECT created_at FROM member WHERE email LIKE '%@demo.local'",
          "SELECT updated_at FROM member WHERE email LIKE '%@demo.local'");

  private static String url;
  private static ConfigurableApplicationContext context;
  private static JdbcTemplate jdbc;

  @BeforeAll
  static void startDemo() {
    url = IntegrationTestBase.recreateDatabase("farmlink_demo") + NON_KST_SESSION;
    context = run("--DEMO_PASSWORD=" + DEMO_PASSWORD);
    jdbc = context.getBean(JdbcTemplate.class);
  }

  @AfterAll
  static void stopDemo() {
    if (context != null) {
      context.close();
    }
  }

  @Test
  @DisplayName(
      "demo 프로필과 DEMO_PASSWORD로 기동하면 구인자 3명·작업자 5명이 USER·ACTIVE·SPROUT로 있고 ADMIN은 부트스트랩 관리자뿐이다")
  void seedsAccounts() {
    List<Map<String, Object>> users =
        jdbc.queryForList(
            "SELECT email, status, grade_code FROM member WHERE member_type = 'USER' ORDER BY"
                + " email");

    assertThat(users).extracting(row -> row.get("email")).containsExactlyElementsOf(SEED_EMAILS);
    assertThat(users).extracting(row -> row.get("status")).containsOnly("ACTIVE");
    assertThat(users).extracting(row -> row.get("grade_code")).containsOnly("SPROUT");
    assertThat(
            jdbc.queryForList("SELECT email FROM member WHERE member_type = 'ADMIN'", String.class))
        .containsExactly(ADMIN_EMAIL);
  }

  @Test
  @DisplayName(
      "[APP-06] demo 프로필로 기동하면 시드 회원의 phone이 poster1~3, worker1~5 순서로 010-0000-0001~010-0000-0008이다")
  void seedMembersHaveFakePhones() {
    List<String> phones =
        jdbc.queryForList(
            "SELECT phone FROM member WHERE email LIKE '%@demo.local' ORDER BY email",
            String.class);

    assertThat(phones).allSatisfy(phone -> assertThat(phone).startsWith("v1:"));
    PhoneCipher phoneCipher = context.getBean(PhoneCipher.class);
    assertThat(phones.stream().map(phoneCipher::decrypt).toList())
        .containsExactly(
            "010-0000-0001",
            "010-0000-0002",
            "010-0000-0003",
            "010-0000-0004",
            "010-0000-0005",
            "010-0000-0006",
            "010-0000-0007",
            "010-0000-0008");
  }

  @Test
  @DisplayName("[MEM-10] demo 프로필로 기동하면 시드 회원의 terms_agreed_at·privacy_agreed_at이 NULL이다")
  void seedMembersHaveNoConsent() {
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT terms_agreed_at, privacy_agreed_at FROM member WHERE email LIKE"
                + " '%@demo.local'");

    assertThat(rows).hasSize(SEED_EMAILS.size());
    assertThat(rows).extracting(row -> row.get("terms_agreed_at")).containsOnlyNulls();
    assertThat(rows).extracting(row -> row.get("privacy_agreed_at")).containsOnlyNulls();
  }

  @Test
  @DisplayName("구인자·작업자 시드 계정은 DEMO_PASSWORD로 로그인하면 200이고 DB 비밀번호는 평문과 다르다")
  void seededAccountsLogIn() throws Exception {
    MockMvc mockMvc =
        MockMvcBuilders.webAppContextSetup((WebApplicationContext) context)
            .apply(springSecurity())
            .build();

    for (String email : List.of("poster1@demo.local", "worker1@demo.local")) {
      mockMvc
          .perform(
              withToken(post("/api/auth/login"))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, DEMO_PASSWORD)))
          .andExpect(status().isOk());
      assertThat(
              jdbc.queryForObject(
                  "SELECT password FROM member WHERE email = ?", String.class, email))
          .isNotEqualTo(DEMO_PASSWORD);
    }
  }

  @Test
  @DisplayName("시드가 이미 들어간 DB에서 DemoSeeder를 다시 실행하면 회원·공고·지원·정산 행 수가 그대로다")
  void rerunKeepsRowCounts() throws Exception {
    Map<String, Long> before = rowCounts();

    context.getBean(DemoSeeder.class).run(null);

    assertThat(before.get("job_post")).isPositive();
    assertThat(rowCounts()).isEqualTo(before);
  }

  @Test
  @DisplayName("[JOB-01] 데모 공고의 품목은 모두 사용 중인 CROP 코드이고 축산 공고와 세부 작업이 있는 공고가 있다")
  void demoJobsUseItemCategories() {
    assertThat(
            count(
                "SELECT COUNT(*) FROM job_post j WHERE NOT EXISTS (SELECT 1 FROM common_code c"
                    + " WHERE c.group_code = 'CROP' AND c.code = j.crop_code AND c.use_yn = 'Y')"))
        .isZero();
    assertThat(count("SELECT COUNT(*) FROM job_post WHERE crop_code = 'LIVESTOCK'")).isPositive();
    assertThat(count("SELECT COUNT(*) FROM job_post WHERE work_detail IS NOT NULL")).isPositive();
    assertThat(count("SELECT COUNT(*) FROM job_post WHERE work_detail IS NULL")).isPositive();
  }

  @Test
  @DisplayName("시연 데이터의 지원·정산·신고·차단 값은 PRD 4절 상태 안이고 active_key 유니크를 어기지 않으며 화면 상태가 한 건 이상씩 있다")
  void demoDataCoversStates() {
    assertThat(distinct("SELECT DISTINCT status FROM job_post"))
        .containsExactlyInAnyOrder("OPEN", "CLOSED", "COMPLETED", "CANCELED", "HIDDEN");
    assertThat(
            count(
                "SELECT COUNT(*) FROM job_post JOIN member ON member.id = job_post.hidden_by"
                    + " WHERE job_post.status = 'HIDDEN' AND member.member_type = 'ADMIN'"
                    + " AND member.email = '"
                    + ADMIN_EMAIL
                    + "'"))
        .isEqualTo(count("SELECT COUNT(*) FROM job_post WHERE status = 'HIDDEN'"))
        .isPositive();
    assertThat(distinct("SELECT DISTINCT status FROM job_application"))
        .containsExactlyInAnyOrder(
            "APPLIED", "ACCEPTED", "REJECTED", "CANCELED", "COMPLETED", "NO_SHOW");
    assertThat(
            distinct("SELECT DISTINCT canceled_by FROM job_application WHERE status = 'CANCELED'"))
        .isNotEmpty()
        .isSubsetOf("APPLICANT", "POSTER", "SYSTEM");
    assertThat(distinct("SELECT DISTINCT status FROM settlement"))
        .containsExactlyInAnyOrder("UNPAID", "PAID");
    assertThat(distinct("SELECT DISTINCT status FROM report"))
        .isNotEmpty()
        .isSubsetOf("RECEIVED", "ACCEPTED", "DISMISSED");
    assertThat(count("SELECT COUNT(*) FROM member_block WHERE released_at IS NULL")).isPositive();
    assertThat(count("SELECT COUNT(*) FROM review")).isPositive();
    assertThat(count("SELECT COUNT(*) FROM grade_history")).isPositive();
    assertThat(
            count(
                "SELECT COUNT(*) FROM (SELECT 1 FROM job_application WHERE active_key IS NOT NULL"
                    + " GROUP BY active_key, job_post_id HAVING COUNT(*) > 1) d"))
        .isZero();
    assertThat(
            count(
                "SELECT COUNT(*) FROM (SELECT 1 FROM report WHERE active_key IS NOT NULL"
                    + " GROUP BY reporter_id, active_key HAVING COUNT(*) > 1) d"))
        .isZero();
    assertThat(
            count(
                "SELECT COUNT(*) FROM (SELECT 1 FROM member_block WHERE active_key IS NOT NULL"
                    + " GROUP BY member_low_id, active_key HAVING COUNT(*) > 1) d"))
        .isZero();
  }

  @Test
  @DisplayName("[JOB-01] demo 프로필로 기동하면 모든 데모 공고에 시작 시간이 있다")
  void demoJobsHaveStartTime() {
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM job_post", Long.class)).isPositive();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_post WHERE start_time IS NULL", Long.class))
        .isZero();
  }

  @Test
  @DisplayName("[JOB-08] demo 프로필로 기동하면 모든 공고에 범위 안의 좌표가 있고 지역이 다른 공고의 좌표는 서로 다르다")
  void demoJobsHaveLocations() {
    assertThat(
            count(
                "SELECT COUNT(*) FROM job_post WHERE latitude IS NULL OR longitude IS NULL"
                    + " OR latitude NOT BETWEEN 33.0 AND 38.7"
                    + " OR longitude NOT BETWEEN 124.5 AND 132.0"))
        .isZero();
    assertThat(
            count(
                "SELECT COUNT(*) FROM job_post a JOIN job_post b ON a.id < b.id"
                    + " WHERE a.region_code <> b.region_code AND a.latitude = b.latitude"
                    + " AND a.longitude = b.longitude"))
        .isZero();
  }

  @Test
  @DisplayName("[JOB-08] demo 프로필로 기동하면 서울 근처 기준의 기본 반경 검색에 1건 이상 있고 제주 공고는 없다")
  void demoRadiusSearchFindsSeoulNotJeju() {
    String near =
        "SELECT COUNT(*) FROM job_post j WHERE j.status = 'OPEN' AND ST_Distance_Sphere("
            + "POINT(j.longitude, j.latitude), POINT(126.9780, 37.5665)) <= 10 * 1000";

    assertThat(count(near)).isPositive();
    assertThat(count(near + " AND j.region_code = '50'")).isZero();
  }

  @Test
  @DisplayName("[JOB-06] demo 프로필로 기동하면 OPEN 공고에 답변이 있는 문의와 답변이 없는 문의가 있다")
  void demoQuestionsOnOpenJobs() {
    String onOpen =
        "SELECT COUNT(*) FROM job_question q JOIN job_post p ON p.id = q.job_post_id"
            + " WHERE p.status = 'OPEN'";

    assertThat(count(onOpen + " AND q.answer IS NOT NULL AND q.answered_at IS NOT NULL"))
        .isPositive();
    assertThat(count(onOpen + " AND q.answer IS NULL AND q.answered_at IS NULL")).isPositive();
    assertThat(
            count(
                "SELECT COUNT(*) FROM job_question q JOIN job_post p ON p.id = q.job_post_id"
                    + " WHERE q.asker_id = p.poster_id OR q.answered_at < q.created_at"
                    + " OR q.created_at < p.created_at"))
        .isZero();
  }

  @Test
  @DisplayName("[NOT-01] demo 프로필로 기동하면 읽은 알림과 안 읽은 알림이 있고 읽은 시각은 만든 시각보다 앞서지 않는다")
  void demoNotificationsHaveReadAndUnread() {
    assertThat(count("SELECT COUNT(*) FROM notification WHERE read_at IS NOT NULL")).isPositive();
    assertThat(count("SELECT COUNT(*) FROM notification WHERE read_at IS NULL")).isPositive();
    assertThat(count("SELECT COUNT(*) FROM notification WHERE read_at < created_at")).isZero();
  }

  @Test
  @DisplayName("[SEK-01] demo 프로필로 기동하면 작업자 역할 회원 세 명의 OPEN 구직 글이 있고 하나는 작업 종류가 비어 있으며 날짜는 실행일 뒤다")
  void demoSeekerPostsOfThreeWorkers() {
    LocalDate today = LocalDate.now(context.getBean(Clock.class));
    String openOfWorkers =
        "FROM seeker_post p JOIN member m ON m.id = p.member_id"
            + " WHERE p.status = 'OPEN' AND m.email LIKE 'worker%@demo.local'";

    assertThat(count("SELECT COUNT(DISTINCT p.member_id) " + openOfWorkers)).isEqualTo(3);
    assertThat(count("SELECT COUNT(*) " + openOfWorkers + " AND p.work_type_code IS NULL"))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT MIN(d.available_date) FROM seeker_post_date d", LocalDate.class))
        .isAfter(today);
    assertThat(
            count(
                "SELECT COUNT(*) FROM seeker_post p WHERE p.first_available_date <> (SELECT"
                    + " MIN(d.available_date) FROM seeker_post_date d WHERE d.seeker_post_id ="
                    + " p.id) OR p.last_available_date <> (SELECT MAX(d.available_date) FROM"
                    + " seeker_post_date d WHERE d.seeker_post_id = p.id)"))
        .isZero();
  }

  @Test
  @DisplayName("[SEK-03] demo 프로필로 기동하면 OPEN 공고에 구인자가 구직 글 작성자에게 보낸 OFFERED 제안이 하나 있다")
  void demoHasOneOfferedOffer() {
    assertThat(count("SELECT COUNT(*) FROM job_offer WHERE status = 'OFFERED'")).isEqualTo(1);
    assertThat(
            count(
                "SELECT COUNT(*) FROM job_offer o JOIN job_post j ON j.id = o.job_post_id"
                    + " JOIN seeker_post s ON s.id = o.seeker_post_id"
                    + " WHERE o.status = 'OFFERED' AND j.status = 'OPEN' AND j.poster_id = o.poster_id"
                    + " AND s.member_id = o.worker_id"))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-04] demo 프로필로 기동하면 응답 시각이 있는 DECLINED 제안이 하나 있다")
  void demoHasOneDeclinedOffer() {
    assertThat(
            count(
                "SELECT COUNT(*) FROM job_offer WHERE status = 'DECLINED'"
                    + " AND responded_at IS NOT NULL AND application_id IS NULL"))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("DB 세션 시간대가 KST가 아니어도 시연 데이터의 날짜와 시각은 주입한 Clock 기준이다")
  void demoTimesFollowInjectedClock() {
    Clock clock = context.getBean(Clock.class);

    assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+14:00");
    assertThat(
            jdbc.queryForObject(
                "SELECT MAX(last_work_date) FROM job_post WHERE status = 'COMPLETED'",
                LocalDate.class))
        .isEqualTo(LocalDate.now(clock).minusDays(4));
    assertThat(
            jdbc.queryForObject("SELECT MAX(t) FROM (" + EVENT_TIMES + ") e", LocalDateTime.class))
        .isBeforeOrEqualTo(LocalDateTime.now(clock));
  }

  @Test
  @DisplayName("시드 회원의 created_at은 그 회원의 공고·지원·등급 이력 시각보다 늦지 않다")
  void seedMembersJoinBeforeTheirActivity() {
    String activity =
        "FROM member m JOIN (SELECT poster_id AS member_id, created_at AS t FROM job_post"
            + " UNION ALL SELECT applicant_id, applied_at FROM job_application"
            + " UNION ALL SELECT member_id, created_at FROM grade_history) a"
            + " ON a.member_id = m.id WHERE m.email LIKE '%@demo.local'";

    assertThat(count("SELECT COUNT(*) " + activity)).isPositive();
    assertThat(count("SELECT COUNT(*) " + activity + " AND m.created_at > a.t")).isZero();
  }

  @Test
  @DisplayName("완료 공고의 completed_at은 그 공고 지원의 finished_at보다 앞서지 않고 finished_at은 마지막 출근 확인 시각이다")
  void completedPostTimelineFollowsServiceRules() {
    String finished =
        "FROM job_post p JOIN job_application a ON a.job_post_id = p.id"
            + " WHERE p.status = 'COMPLETED' AND a.finished_at IS NOT NULL";

    assertThat(count("SELECT COUNT(*) " + finished)).isPositive();
    assertThat(count("SELECT COUNT(*) " + finished + " AND p.completed_at < a.finished_at"))
        .isZero();
    assertThat(
            count(
                "SELECT COUNT(*) "
                    + finished
                    + " AND NOT a.finished_at <=> (SELECT MAX(s.checked_at) FROM work_schedule s"
                    + " WHERE s.application_id = a.id)"))
        .isZero();
  }

  @Test
  @DisplayName("demo 프로필이고 DEMO_PASSWORD가 빈 값이면 설정 바인딩 검증 실패로 기동이 실패한다")
  void blankDemoPasswordFailsToStart() {
    assertThatThrownBy(() -> run("--DEMO_PASSWORD=").close())
        .hasRootCauseInstanceOf(BindValidationException.class)
        .rootCause()
        .hasMessageContaining("farmlink.demo");
  }

  private static Map<String, Long> rowCounts() {
    Map<String, Long> counts = new LinkedHashMap<>();
    for (String table :
        List.of(
            "member",
            "job_post",
            "job_application",
            "settlement",
            "job_question",
            "notification",
            "seeker_post",
            "job_offer")) {
      counts.put(table, count("SELECT COUNT(*) FROM " + table));
    }
    return counts;
  }

  private static List<String> distinct(String sql) {
    return jdbc.queryForList(sql, String.class);
  }

  private static long count(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  private static ConfigurableApplicationContext run(String... demoArgs) {
    List<String> args =
        new ArrayList<>(
            List.of(
                "--server.port=0",
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=" + IntegrationTestBase.dbUsername(),
                "--spring.datasource.password=" + IntegrationTestBase.dbPassword(),
                "--ADMIN_EMAIL=" + ADMIN_EMAIL,
                "--ADMIN_PASSWORD=fakeadmin1234",
                "--PRIVACY_ENCRYPTION_KEYS=1=" + PRIVACY_KEY,
                "--PRIVACY_ACTIVE_KEY_VERSION=1"));
    args.addAll(List.of(demoArgs));
    return new SpringApplicationBuilder(FarmlinkApplication.class)
        .profiles("demo")
        .web(WebApplicationType.SERVLET)
        .run(args.toArray(String[]::new));
  }
}
