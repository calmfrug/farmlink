package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.farmlink.FarmlinkApplication;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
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
    assumeTrue(System.getenv("ALLOWED_HOSTS") == null, "ALLOWED_HOSTS가 export돼 있음");
    assertStartFails();
  }

  @Test
  @DisplayName("prod 프로필이고 ALLOWED_HOSTS=example.com이면 허용 Host 검사로 기동이 실패하지 않는다")
  void prodWithAllowedHostsStarts() {
    try (ConfigurableApplicationContext context = run("--ALLOWED_HOSTS=example.com")) {
      context
          .getBean(org.springframework.jdbc.core.JdbcTemplate.class)
          .update("DELETE FROM member WHERE member_type = 'ADMIN'");
      assertThat(context.getEnvironment().getProperty("farmlink.allowed-hosts"))
          .isEqualTo("example.com");
      StrictHttpFirewall firewall = context.getBean(StrictHttpFirewall.class);
      assertThat(firewall.getFirewalledRequest(requestTo("example.com"))).isNotNull();
      assertThatThrownBy(() -> firewall.getFirewalledRequest(requestTo("evil.com")))
          .isInstanceOf(RequestRejectedException.class);
    }
  }

  @Test
  @DisplayName("prod 프로필이고 ADMIN_PASSWORD가 빈 문자열이면 설정 바인딩 검증 실패로 기동이 실패한다")
  void prodWithBlankAdminPasswordFailsToStart() {
    assertThatThrownBy(() -> run("--ALLOWED_HOSTS=example.com", "--ADMIN_PASSWORD="))
        .hasRootCauseInstanceOf(BindValidationException.class)
        .rootCause()
        .hasMessageContaining("farmlink.admin");
  }

  @Test
  @DisplayName("ADMIN이 이미 있어도 prod 프로필을 ADMIN_PASSWORD 미설정으로 기동하면 설정 바인딩 검증 실패로 실패한다")
  void prodWithoutAdminPasswordFailsToStartEvenWithExistingAdmin() {
    assumeTrue(System.getenv("ADMIN_PASSWORD") == null, "ADMIN_PASSWORD가 export돼 있음");
    JdbcTemplate jdbc =
        new JdbcTemplate(
            new DriverManagerDataSource(
                IntegrationTestBase.jdbcUrl(),
                IntegrationTestBase.dbUsername(),
                IntegrationTestBase.dbPassword()));
    try (ConfigurableApplicationContext context = run("--ALLOWED_HOSTS=example.com")) {
      context.getId();
    }
    try {
      jdbc.update("DELETE FROM member WHERE member_type = 'ADMIN'");
      MemberFixture.insert(
          jdbc, new BCryptPasswordEncoder(), "existing-admin@farm.com", "ADMIN", "ACTIVE");

      assertThatThrownBy(() -> runWithoutAdminPassword("--ALLOWED_HOSTS=example.com"))
          .hasRootCauseInstanceOf(BindValidationException.class)
          .rootCause()
          .hasMessageContaining("farmlink.admin");
    } finally {
      jdbc.update("DELETE FROM member WHERE member_type = 'ADMIN'");
    }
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
            .web(WebApplicationType.SERVLET);
    List<String> args =
        new ArrayList<>(
            List.of(
                "--server.port=0",
                "--ADMIN_EMAIL=fake-admin@farm.com",
                "--spring.datasource.url=" + IntegrationTestBase.jdbcUrl(),
                "--spring.datasource.username=" + IntegrationTestBase.dbUsername(),
                "--spring.datasource.password=" + IntegrationTestBase.dbPassword()));
    if (List.of(extraArgs).stream().noneMatch(a -> a.startsWith("--ADMIN_PASSWORD"))) {
      args.add("--ADMIN_PASSWORD=fakeadmin1234");
    }
    args.addAll(List.of(extraArgs));
    return app.run(args.toArray(String[]::new));
  }

  private ConfigurableApplicationContext runWithoutAdminPassword(String... extraArgs) {
    List<String> args =
        new ArrayList<>(
            List.of(
                "--server.port=0",
                "--ADMIN_EMAIL=fake-admin@farm.com",
                "--spring.datasource.url=" + IntegrationTestBase.jdbcUrl(),
                "--spring.datasource.username=" + IntegrationTestBase.dbUsername(),
                "--spring.datasource.password=" + IntegrationTestBase.dbPassword()));
    args.addAll(List.of(extraArgs));
    return new SpringApplicationBuilder(FarmlinkApplication.class)
        .profiles("prod")
        .web(WebApplicationType.SERVLET)
        .run(args.toArray(String[]::new));
  }

  private void assertStartFails(String... extraArgs) {
    assertThatThrownBy(
            () -> {
              try (ConfigurableApplicationContext context = run(extraArgs)) {
                context.getId();
              }
            })
        .rootCause()
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("farmlink.allowed-hosts");
  }
}
