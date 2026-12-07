package com.farmlink;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
class FarmlinkApplicationTest extends IntegrationTestBase {

  @Autowired private ApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private MockMvc mockMvc;

  @Test
  @DisplayName("애플리케이션 컨텍스트가 Testcontainers MySQL로 뜬다")
  void contextLoads() {
    assertThat(context).isNotNull();
  }

  @Test
  @DisplayName("Flyway 자동 설정이 활성화되어 Flyway 빈이 있다")
  void flywayBeanExists() {
    assertThat(context.getBeansOfType(Flyway.class)).isNotEmpty();
  }

  @Test
  @DisplayName("테스트 MySQL 컨테이너가 Asia/Seoul(+09:00)·utf8mb4_unicode_ci로 뜬다")
  void testMysqlUsesSeoulTimeZoneAndUtf8mb4() {
    String globalTimeZone = jdbcTemplate.queryForObject("SELECT @@global.time_zone", String.class);
    String sessionOffset =
        jdbcTemplate.queryForObject(
            "SELECT TIME_FORMAT(TIMEDIFF(NOW(), UTC_TIMESTAMP()), '%H:%i')", String.class);
    String collation = jdbcTemplate.queryForObject("SELECT @@collation_server", String.class);
    String charset = jdbcTemplate.queryForObject("SELECT @@character_set_server", String.class);

    assertThat(globalTimeZone).isEqualTo("+09:00");
    assertThat(sessionOffset).isEqualTo("09:00");
    assertThat(collation).isEqualTo("utf8mb4_unicode_ci");
    assertThat(charset).isEqualTo("utf8mb4");
  }

  @Test
  @DisplayName("다른 테스트의 업로드 probe 엔드포인트가 /v3/api-docs에 섞이지 않는다")
  void apiDocsDoNotContainTestEndpoints() throws Exception {
    MockHttpServletResponse response =
        mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse();

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(response.getContentAsString()).contains("\"openapi\"");
    assertThat(response.getContentAsString()).doesNotContain("/test/upload");
  }
}
