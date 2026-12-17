package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JobPostFulltextMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName("[JOB-03] 마이그레이션을 적용한 DB의 job_post에는 세 FULLTEXT 인덱스가 ERD의 열 순서대로 있다")
  void createsThreeFulltextIndexes() {
    String url = recreateDatabase("farmlink_v38");
    Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));

    assertFulltextIndex(jdbc, "ft_job_post_all", "title,description,work_detail");
    assertFulltextIndex(jdbc, "ft_job_post_title", "title");
    assertFulltextIndex(jdbc, "ft_job_post_content", "description,work_detail");
  }

  private static void assertFulltextIndex(
      JdbcTemplate jdbc, String indexName, String expectedColumns) {
    String columns =
        jdbc.queryForObject(
            "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)"
                + " FROM information_schema.STATISTICS"
                + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'job_post'"
                + " AND INDEX_NAME = ?",
            String.class,
            indexName);
    String type =
        jdbc.queryForObject(
            "SELECT INDEX_TYPE FROM information_schema.STATISTICS"
                + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'job_post'"
                + " AND INDEX_NAME = ? LIMIT 1",
            String.class,
            indexName);

    assertThat(columns).as(indexName).isEqualTo(expectedColumns);
    assertThat(type).as(indexName).isEqualTo("FULLTEXT");
  }
}
