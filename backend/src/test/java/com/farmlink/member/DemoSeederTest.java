package com.farmlink.member;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.FarmlinkApplication;
import com.farmlink.member.service.DemoSeeder;
import com.farmlink.support.IntegrationTestBase;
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
  private static final String ADMIN_EMAIL = "fake-admin@farm.com";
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

  private static String url;
  private static ConfigurableApplicationContext context;
  private static JdbcTemplate jdbc;

  @BeforeAll
  static void startDemo() {
    url = IntegrationTestBase.recreateDatabase("farmlink_demo");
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
  @DisplayName("시연 데이터의 지원·정산·신고·차단 값은 PRD 4절 상태 안이고 active_key 유니크를 어기지 않으며 화면 상태가 한 건 이상씩 있다")
  void demoDataCoversStates() {
    assertThat(distinct("SELECT DISTINCT status FROM job_post"))
        .containsExactlyInAnyOrder(
            "PENDING", "REJECTED", "OPEN", "CLOSED", "COMPLETED", "CANCELED");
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
  @DisplayName("demo 프로필이고 DEMO_PASSWORD가 빈 값이면 설정 바인딩 검증 실패로 기동이 실패한다")
  void blankDemoPasswordFailsToStart() {
    assertThatThrownBy(() -> run("--DEMO_PASSWORD=").close())
        .hasRootCauseInstanceOf(BindValidationException.class)
        .rootCause()
        .hasMessageContaining("farmlink.demo");
  }

  private static Map<String, Long> rowCounts() {
    Map<String, Long> counts = new LinkedHashMap<>();
    for (String table : List.of("member", "job_post", "job_application", "settlement")) {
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
                "--ADMIN_PASSWORD=fakeadmin1234"));
    args.addAll(List.of(demoArgs));
    return new SpringApplicationBuilder(FarmlinkApplication.class)
        .profiles("demo")
        .web(WebApplicationType.SERVLET)
        .run(args.toArray(String[]::new));
  }
}
