package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class BatchLookupIndexMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "V40은 notification(application_id, type), job_application(applied_at), job_application_date(work_date) 인덱스를 더한다")
  void addsBatchLookupIndexes() {
    String url = recreateDatabase("farmlink_v40");
    flyway(url, "39").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));

    flyway(url).migrate();

    assertThat(indexColumns(jdbc, "notification", "idx_notification_application_type"))
        .containsExactly("application_id,type");
    assertThat(indexColumns(jdbc, "job_application", "idx_job_application_applied_at"))
        .containsExactly("applied_at");
    assertThat(indexColumns(jdbc, "job_application_date", "idx_job_application_date_work_date"))
        .containsExactly("work_date");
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

  private static Flyway flyway(String url) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .load();
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
