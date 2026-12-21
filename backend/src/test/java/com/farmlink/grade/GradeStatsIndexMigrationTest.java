package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class GradeStatsIndexMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName("V43은 job_application에 지각 취소 커버링 인덱스를 더하고 FK 인덱스는 그대로 둔다")
  void addsPosterLateCancelCoveringIndex() {
    String url = recreateDatabase("farmlink_v43");
    flyway(url, "42").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));

    flyway(url, "43").migrate();

    assertThat(indexColumns(jdbc, "job_application", "idx_job_application_post_status_cancel"))
        .containsExactly("job_post_id,status,canceled_by,canceled_at,accepted_at");
    assertThat(indexColumns(jdbc, "job_application", "idx_job_application_job_post"))
        .containsExactly("job_post_id");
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
