package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.FarmlinkApplication;
import com.farmlink.support.IntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.context.ConfigurableApplicationContext;

class RequiredAdminProfilesTest {

  @ParameterizedTest
  @ValueSource(strings = {"demo", "e2e"})
  @DisplayName("demo·e2e 프로필이고 ADMIN_PASSWORD가 빈 값이면 설정 바인딩 검증 실패로 기동이 실패한다")
  void blankAdminPasswordFailsToStart(String profile) {
    assertThatThrownBy(() -> run(profile, "--ADMIN_EMAIL=fake-admin@farm.com", "--ADMIN_PASSWORD="))
        .hasRootCauseInstanceOf(BindValidationException.class)
        .rootCause()
        .hasMessageContaining("farmlink.admin");
  }

  @ParameterizedTest
  @ValueSource(strings = {"demo", "e2e"})
  @DisplayName("demo·e2e 프로필이고 ADMIN_EMAIL이 빈 값이면 설정 바인딩 검증 실패로 기동이 실패한다")
  void blankAdminEmailFailsToStart(String profile) {
    assertThatThrownBy(() -> run(profile, "--ADMIN_EMAIL=", "--ADMIN_PASSWORD=fakeadmin1234"))
        .hasRootCauseInstanceOf(BindValidationException.class)
        .rootCause()
        .hasMessageContaining("farmlink.admin");
  }

  @ParameterizedTest
  @ValueSource(strings = {"demo", "e2e"})
  @DisplayName("demo·e2e 프로필이고 ADMIN_EMAIL·ADMIN_PASSWORD가 있으면 기동한다")
  void startsWithAdminVariables(String profile) {
    String url = IntegrationTestBase.recreateDatabase("farmlink_required_admin");
    try (ConfigurableApplicationContext context =
        runOn(
            profile, url, "--ADMIN_EMAIL=fake-admin@farm.com", "--ADMIN_PASSWORD=fakeadmin1234")) {
      assertThat(context.isActive()).isTrue();
    }
  }

  private static ConfigurableApplicationContext run(String profile, String... adminArgs) {
    return runOn(profile, IntegrationTestBase.jdbcUrl(), adminArgs);
  }

  private static ConfigurableApplicationContext runOn(
      String profile, String url, String... adminArgs) {
    List<String> args =
        new ArrayList<>(
            List.of(
                "--server.port=0",
                "--DEMO_PASSWORD=FakeDemo1234!",
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=" + IntegrationTestBase.dbUsername(),
                "--spring.datasource.password=" + IntegrationTestBase.dbPassword(),
                "--PRIVACY_ENCRYPTION_KEYS=1=MDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDA=",
                "--PRIVACY_ACTIVE_KEY_VERSION=1"));
    args.addAll(List.of(adminArgs));
    return new SpringApplicationBuilder(FarmlinkApplication.class)
        .profiles(profile)
        .web(WebApplicationType.SERVLET)
        .run(args.toArray(String[]::new));
  }
}
