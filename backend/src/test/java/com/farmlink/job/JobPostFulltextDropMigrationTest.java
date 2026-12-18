package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JobPostFulltextDropMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName("[JOB-03] 마이그레이션을 적용한 DB의 job_post에는 FULLTEXT 인덱스가 없다")
  void dropsFulltextIndexes() {
    String url = recreateDatabase("farmlink_v39");
    Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));

    Integer count =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.STATISTICS"
                + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'job_post'"
                + " AND INDEX_TYPE = 'FULLTEXT'",
            Integer.class);

    assertThat(count).isZero();
  }
}
