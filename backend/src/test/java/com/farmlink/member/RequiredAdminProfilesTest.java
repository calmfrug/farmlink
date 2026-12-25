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
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

class RequiredAdminProfilesTest {

  private static final String MISSING_ADMIN = "관리자 계정이 없어 ADMIN_EMAIL과 ADMIN_PASSWORD가 필요합니다.";

  @ParameterizedTest
  @ValueSource(strings = {"demo", "e2e"})
  @DisplayName("demo·e2e 프로필이고 ADMIN이 없는 DB에서 ADMIN_PASSWORD가 빈 값이면 관리자 부트스트랩이 기동을 실패시킨다")
  void blankAdminPasswordFailsToStart(String profile) {
    String url = IntegrationTestBase.recreateDatabase("farmlink_required_admin");
    assertThatThrownBy(
            () -> runOn(profile, url, "--ADMIN_EMAIL=fake-admin@farm.com", "--ADMIN_PASSWORD="))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(MISSING_ADMIN);
  }

  @ParameterizedTest
  @ValueSource(strings = {"demo", "e2e"})
  @DisplayName("demo·e2e 프로필이고 ADMIN이 없는 DB에서 ADMIN_EMAIL이 빈 값이면 관리자 부트스트랩이 기동을 실패시킨다")
  void blankAdminEmailFailsToStart(String profile) {
    String url = IntegrationTestBase.recreateDatabase("farmlink_required_admin");
    assertThatThrownBy(
            () -> runOn(profile, url, "--ADMIN_EMAIL=", "--ADMIN_PASSWORD=fakeadmin1234"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(MISSING_ADMIN);
  }

  @ParameterizedTest
  @ValueSource(strings = {"demo", "e2e"})
  @DisplayName(
      "demo·e2e 프로필이고 ADMIN_EMAIL·ADMIN_PASSWORD가 있으면 기동하고 만든 관리자는 비밀번호 변경이 필요 없고 인증 앱 등록도 강제하지 않으며, 그 뒤에는 두 값이 비어도 기동한다")
  void startsWithAdminVariables(String profile) {
    String url = IntegrationTestBase.recreateDatabase("farmlink_required_admin");
    try (ConfigurableApplicationContext context =
        runOn(
            profile, url, "--ADMIN_EMAIL=fake-admin@farm.com", "--ADMIN_PASSWORD=fakeadmin1234")) {
      assertThat(context.isActive()).isTrue();
      assertThat(
              context
                  .getBean(JdbcTemplate.class)
                  .queryForObject(
                      "SELECT password_change_required FROM member WHERE member_type = 'ADMIN'",
                      Boolean.class))
          .isFalse();
      assertThat(context.getBean(AdminOtpProperties.class).otpRequired()).isFalse();
    }
    try (ConfigurableApplicationContext context =
        runOn(profile, url, "--ADMIN_EMAIL=", "--ADMIN_PASSWORD=")) {
      assertThat(context.isActive()).isTrue();
    }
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
