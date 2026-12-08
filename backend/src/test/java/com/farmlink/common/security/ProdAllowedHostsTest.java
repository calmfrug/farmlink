package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.farmlink.FarmlinkApplication;
import com.farmlink.support.IntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** MySQL 컨테이너는 IntegrationTestBase가 띄운 것을 쓴다(클래스 로딩 때 시작). */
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
    // 값이 없을 때 yml이 기본값을 채우지 않는지 본다. 셸에 ALLOWED_HOSTS가 있으면 건너뛴다.
    assumeTrue(System.getenv("ALLOWED_HOSTS") == null, "ALLOWED_HOSTS가 export돼 있음");
    assertStartFails();
  }

  private void assertStartFails(String... extraArgs) {
    SpringApplicationBuilder app =
        new SpringApplicationBuilder(FarmlinkApplication.class)
            .profiles("prod")
            .web(WebApplicationType.SERVLET);
    List<String> args =
        new ArrayList<>(
            List.of(
                "--server.port=0",
                "--spring.datasource.url=" + IntegrationTestBase.jdbcUrl(),
                "--spring.datasource.username=" + IntegrationTestBase.dbUsername(),
                "--spring.datasource.password=" + IntegrationTestBase.dbPassword()));
    args.addAll(List.of(extraArgs));

    assertThatThrownBy(() -> app.run(args.toArray(String[]::new)))
        .rootCause()
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("farmlink.allowed-hosts");
  }
}
