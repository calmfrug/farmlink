package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.FarmlinkApplication;
import com.farmlink.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** MySQL 컨테이너는 IntegrationTestBase가 띄운 것을 쓴다(클래스 로딩 때 시작). */
class ProdAllowedHostsTest {

  @Test
  @DisplayName("prod 프로필이고 ALLOWED_HOSTS가 빈 값이면 컨텍스트 기동이 실패한다")
  void prodWithBlankAllowedHostsFailsToStart() {
    // command-line args는 profile yml(${ALLOWED_HOSTS:}, ${DB_URL:})과 환경 변수보다 우선한다.
    SpringApplicationBuilder app =
        new SpringApplicationBuilder(FarmlinkApplication.class)
            .profiles("prod")
            .web(WebApplicationType.SERVLET);
    String[] args = {
      "--server.port=0",
      "--farmlink.allowed-hosts=",
      "--spring.datasource.url=" + IntegrationTestBase.jdbcUrl(),
      "--spring.datasource.username=" + IntegrationTestBase.dbUsername(),
      "--spring.datasource.password=" + IntegrationTestBase.dbPassword()
    };

    assertThatThrownBy(() -> app.run(args))
        .rootCause()
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("farmlink.allowed-hosts");
  }
}
