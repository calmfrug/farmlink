package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JobCountCoveringIndexMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName("V42는 job_post의 (status, poster_id) 인덱스를 (status, blinded_at, poster_id)로 바꾼다")
  void replacesPosterIndexWithCoveringIndex() {
    String url = recreateDatabase("farmlink_v42");
    flyway(url, "41").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));

    flyway(url, "42").migrate();

    assertThat(indexColumns(jdbc, "job_post", "idx_job_post_status_poster")).isEmpty();
    assertThat(indexColumns(jdbc, "job_post", "idx_job_post_status_blinded_poster"))
        .containsExactly("status,blinded_at,poster_id");
  }

  private static List<String> indexColumns(JdbcTemplate jdbc, String table, String index) {
    return jdbc.queryForList(
        "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) FROM information_schema.STATISTICS"
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?"
            + " GROUP BY INDEX_NAME",
        String.class,
        table,
        index);
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
