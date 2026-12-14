package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JobPostLocationMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[JOB-08] V23까지 적용한 DB에 V24를 적용하면 기존 공고의 좌표는 NULL이고 좌표 CHECK와 (status, latitude, longitude) 인덱스가 생긴다")
  void addsLocationColumns() {
    String url = recreateDatabase("farmlink_v24");
    flyway(url, "23").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v24@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    long poster = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    jdbc.update(insert("NULL, NULL"), poster);

    flyway(url, "24").migrate();

    assertThat(jdbc.queryForMap("SELECT latitude, longitude FROM job_post"))
        .containsEntry("latitude", null)
        .containsEntry("longitude", null);
    assertThatThrownBy(() -> jdbc.update(insert("36.5, NULL"), poster))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(() -> jdbc.update(insert("32.9, 128.0"), poster))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(() -> jdbc.update(insert("36.5, 132.1"), poster))
        .isInstanceOf(DataAccessException.class);
    assertThat(jdbc.update(insert("36.5, 128.0"), poster)).isEqualTo(1);
    assertThat(
            jdbc.queryForList(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) FROM"
                    + " information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND"
                    + " TABLE_NAME = 'job_post' GROUP BY INDEX_NAME",
                String.class))
        .contains("status,latitude,longitude");
  }

  private static String insert(String coordinates) {
    String columns = coordinates.equals("NULL, NULL") ? "" : ", latitude, longitude";
    String values = coordinates.equals("NULL, NULL") ? "" : ", " + coordinates;
    return "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code,"
        + " address, start_time, end_time, headcount, daily_wage, first_work_date,"
        + " last_work_date, status, created_at, updated_at"
        + columns
        + ") VALUES (?, '사과 수확', '47', 'APPLE', 'HARVEST', '경북 안동시', '08:00', '17:00', 2,"
        + " 120000, '2031-04-01', '2031-04-01', 'OPEN', NOW(), NOW()"
        + values
        + ")";
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
