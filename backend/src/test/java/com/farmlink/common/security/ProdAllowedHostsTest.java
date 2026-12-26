package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
import static org.springframework.core.env.StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME;

import com.farmlink.FarmlinkApplication;
import com.farmlink.member.AdminOtpProperties;
import com.farmlink.notification.service.PushSubscriptionService;
import com.farmlink.support.IntegrationTestBase;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.security.web.firewall.StrictHttpFirewall;

class ProdAllowedHostsTest {

  @Test
  @DisplayName("prod 프로필이고 ALLOWED_HOSTS가 빈 값이면 컨텍스트 기동이 실패한다")
  void prodWithBlankAllowedHostsFailsToStart() {
    // prod yml이 읽는 환경 변수 이름으로 넣는다. command-line args는 환경 변수보다 우선한다.
    assertStartFails("--ALLOWED_HOSTS=");
  }

  @Test
  @DisplayName("prod 프로필이고 ALLOWED_HOSTS가 없으면 컨텍스트 기동이 실패한다")
  void prodWithoutAllowedHostsFailsToStart() {
    assumeTrue(notConfigured("ALLOWED_HOSTS"), "ALLOWED_HOSTS가 환경 변수나 시스템 속성으로 설정돼 있음");
    assertStartFails();
  }

  @Test
  @DisplayName("prod 프로필이고 ALLOWED_HOSTS 항목에 포트가 붙어 있으면 컨텍스트 기동이 실패한다")
  void prodWithPortInAllowedHostsFailsToStart() {
    assertStartFails("--ALLOWED_HOSTS=example.com:8080");
  }

  @Nested
  @TestInstance(TestInstance.Lifecycle.PER_CLASS)
  @DisplayName("prod 프로필이고 ALLOWED_HOSTS=example.com이면")
  class WithExampleHost {

    ConfigurableApplicationContext context;

    @BeforeAll
    void start() {
      context = run("--ALLOWED_HOSTS=example.com");
    }

    @AfterAll
    void stop() {
      context.getBean(JdbcTemplate.class).update("DELETE FROM member WHERE member_type = 'ADMIN'");
      context.close();
    }

    @Test
    @DisplayName("farmlink.allowed-hosts에 example.com이 바인딩된다")
    void bindsAllowedHosts() {
      assertThat(context.getEnvironment().getProperty("farmlink.allowed-hosts"))
          .isEqualTo("example.com");
    }

    @Test
    @DisplayName("Host가 example.com인 요청은 방화벽을 통과한다")
    void allowsConfiguredHost() {
      StrictHttpFirewall firewall = context.getBean(StrictHttpFirewall.class);

      assertThat(firewall.getFirewalledRequest(requestTo("example.com"))).isNotNull();
    }

    @Test
    @DisplayName("Host가 evil.com인 요청은 방화벽이 거절한다")
    void rejectsOtherHost() {
      StrictHttpFirewall firewall = context.getBean(StrictHttpFirewall.class);

      assertThatThrownBy(() -> firewall.getFirewalledRequest(requestTo("evil.com")))
          .isInstanceOf(RequestRejectedException.class);
    }

    @Test
    @DisplayName("[NOT-03] VAPID_PUBLIC_KEY가 없으면 공개 키는 빈 문자열이다")
    void publicKeyIsEmptyWhenVapidPublicKeyIsNotConfigured() {
      assertThat(context.getBean(PushSubscriptionService.class).publicKey()).isEmpty();
    }
  }

  @Test
  @DisplayName("prod 프로필이고 ADMIN이 없는 DB에서 ADMIN_PASSWORD가 빈 문자열이면 관리자 부트스트랩이 기동을 실패시킨다")
  void prodWithBlankAdminPasswordFailsToStart() {
    String url = IntegrationTestBase.recreateDatabase("farmlink_prod_admin");
    assertThatThrownBy(() ->
            runOn(
                url,
                "--ALLOWED_HOSTS=example.com",
                "--ADMIN_EMAIL=fake-admin@farm.com",
                "--ADMIN_PASSWORD="))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("관리자 계정이 없어 ADMIN_EMAIL과 ADMIN_PASSWORD가 필요합니다.");
  }

  @Test
  @DisplayName(
      "prod 프로필이 만든 관리자는 비밀번호 변경이 필요하고 인증 앱 등록을 강제하며, ADMIN이 있으면 ADMIN_EMAIL·ADMIN_PASSWORD 없이도 기동한다")
  void prodStartsWithoutAdminVariablesWhenAdminExists() {
    String url = IntegrationTestBase.recreateDatabase("farmlink_prod_admin");
    try (ConfigurableApplicationContext context =
        runOn(
            url,
            "--ALLOWED_HOSTS=example.com",
            "--ADMIN_EMAIL=fake-admin@farm.com",
            "--ADMIN_PASSWORD=fakeadmin1234")) {
      assertThat(
              context
                  .getBean(JdbcTemplate.class)
                  .queryForObject(
                      "SELECT password_change_required FROM member WHERE member_type = 'ADMIN'",
                      Boolean.class))
          .isTrue();
      assertThat(context.getBean(AdminOtpProperties.class).otpRequired()).isTrue();
    }

    try (ConfigurableApplicationContext context =
        runOn(url, "--ALLOWED_HOSTS=example.com", "--ADMIN_EMAIL=", "--ADMIN_PASSWORD=")) {
      assertThat(context.isActive()).isTrue();
    }
  }

  private static boolean notConfigured(String name) {
    return System.getenv(name) == null && System.getProperty(name) == null;
  }

  private static void hideVapidPublicKey(ConfigurableEnvironment environment) {
    Map<String, Object> variables = new HashMap<>(environment.getSystemEnvironment());
    Map<String, Object> properties = new HashMap<>(environment.getSystemProperties());
    variables.remove("VAPID_PUBLIC_KEY");
    properties.remove("VAPID_PUBLIC_KEY");
    MutablePropertySources sources = environment.getPropertySources();
    sources.replace(
        SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
        new SystemEnvironmentPropertySource(SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables));
    sources.replace(
        SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
        new MapPropertySource(SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME, properties));
  }

  private static MockHttpServletRequest requestTo(String host) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
    request.setServerName(host);
    return request;
  }

  private ConfigurableApplicationContext run(String... extraArgs) {
    SpringApplicationBuilder app =
        new SpringApplicationBuilder(FarmlinkApplication.class)
            .profiles("prod")
            .web(WebApplicationType.SERVLET)
            .initializers(context -> hideVapidPublicKey(context.getEnvironment()));
    List<String> args =
        new ArrayList<>(
            List.of(
                "--server.port=0",
                "--ADMIN_EMAIL=fake-admin@farm.com",
                "--VAPID_PRIVATE_KEY=",
                "--VAPID_SUBJECT=",
                "--spring.datasource.url=" + IntegrationTestBase.jdbcUrl(),
                "--DB_MIGRATION_USERNAME=" + IntegrationTestBase.migrationUsername(),
                "--DB_MIGRATION_PASSWORD=" + IntegrationTestBase.migrationPassword(),
                "--spring.datasource.username=" + IntegrationTestBase.dbUsername(),
                "--spring.datasource.password=" + IntegrationTestBase.dbPassword(),
                "--PRIVACY_ENCRYPTION_KEYS=1=MDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDA=",
                "--PRIVACY_ACTIVE_KEY_VERSION=1"));
    if (List.of(extraArgs).stream().noneMatch(a -> a.startsWith("--ADMIN_PASSWORD"))) {
      args.add("--ADMIN_PASSWORD=fakeadmin1234");
    }
    args.addAll(List.of(extraArgs));
    return app.run(args.toArray(String[]::new));
  }

  private ConfigurableApplicationContext runOn(String url, String... extraArgs) {
    List<String> args =
        new ArrayList<>(
            List.of(
                "--server.port=0",
                "--VAPID_PRIVATE_KEY=",
                "--VAPID_SUBJECT=",
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=" + IntegrationTestBase.dbUsername(),
                "--spring.datasource.password=" + IntegrationTestBase.dbPassword(),
                "--PRIVACY_ENCRYPTION_KEYS=1=MDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDA=",
                "--PRIVACY_ACTIVE_KEY_VERSION=1"));
    args.addAll(List.of(extraArgs));
    return new SpringApplicationBuilder(FarmlinkApplication.class)
        .profiles("prod")
        .web(WebApplicationType.SERVLET)
        .run(args.toArray(String[]::new));
  }

  private void assertStartFails(String... extraArgs) {
    assertThatThrownBy(() -> run(extraArgs).close())
        .rootCause()
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("farmlink.allowed-hosts");
  }
}
