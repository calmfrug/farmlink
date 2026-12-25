package com.farmlink.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.security.MemberStatusReader;
import com.farmlink.support.IntegrationTestBase;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class DataSourceUnavailableTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired DataSource dataSource;
  @Autowired MemberStatusReader memberStatusReader;

  private interface ExhaustedPoolBody {
    void run() throws Exception;
  }

  private void withExhaustedPool(ExhaustedPoolBody body) throws Exception {
    HikariDataSource hikari = dataSource.unwrap(HikariDataSource.class);
    long originalTimeout = hikari.getConnectionTimeout();
    List<Connection> held = new ArrayList<>();
    try {
      for (int i = 0; i < hikari.getMaximumPoolSize(); i++) {
        held.add(hikari.getConnection());
      }
      hikari.setConnectionTimeout(250);
      body.run();
    } finally {
      try {
        for (Connection connection : held) {
          connection.close();
        }
      } finally {
        hikari.setConnectionTimeout(originalTimeout);
      }
    }
  }

  @Test
  @DisplayName("풀의 커넥션을 모두 빌린 상태의 GET /api/jobs는 503 SERVICE_UNAVAILABLE이고 fieldErrors가 빈 배열이다")
  void poolExhaustedReturns503() throws Exception {
    withExhaustedPool(() ->
        mockMvc
            .perform(get("/api/jobs"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
            .andExpect(jsonPath("$.message").value(ErrorCode.SERVICE_UNAVAILABLE.message()))
            .andExpect(jsonPath("$.fieldErrors", hasSize(0))));
  }

  @Test
  @DisplayName("풀이 고갈된 상태의 트랜잭션 없는 매퍼 호출 예외는 SQLTransientConnectionException을 원인 사슬에 가진다")
  void mapperCallCauseIsTransientConnection() throws Exception {
    withExhaustedPool(() -> {
      Throwable thrown = catchThrowable(() -> memberStatusReader.isCurrent(1L, 0));

      assertThat(TransientConnectionFailure.matches(thrown)).isTrue();
    });
  }

  @Test
  @DisplayName("Hikari maximumPoolSize는 application.yml 값 10이다")
  void maximumPoolSizeMatchesApplicationYml() throws Exception {
    assertThat(dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize()).isEqualTo(10);
  }

  @Test
  @DisplayName("Hikari connectionTimeout은 application.yml 값 5000ms다")
  void connectionTimeoutMatchesApplicationYml() throws Exception {
    assertThat(dataSource.unwrap(HikariDataSource.class).getConnectionTimeout()).isEqualTo(5000);
  }
}
