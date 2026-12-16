package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ItemCategoryMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[JOB-01] V27까지 적용한 DB에 APPLE·RICE·ETC 공고가 있을 때 V28을 적용하면 FRUIT·GRAIN·ETC와 세부 작업 사과·벼·NULL이 되고 옛 코드 행은 use_yn N으로 남으며 그룹 이름은 품목이다")
  void movesOldCropCodes() {
    String url = recreateDatabase("farmlink_v28");
    flyway(url, "27").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v28@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    long poster = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    long apple = insertJob(jdbc, poster, "APPLE");
    long rice = insertJob(jdbc, poster, "RICE");
    long etc = insertJob(jdbc, poster, "ETC");

    flyway(url, "28").migrate();

    assertThat(cropOf(jdbc, apple)).isEqualTo("FRUIT:사과");
    assertThat(cropOf(jdbc, rice)).isEqualTo("GRAIN:벼");
    assertThat(cropOf(jdbc, etc)).isEqualTo("ETC:null");
    assertThat(
            jdbc.queryForList(
                "SELECT code FROM common_code WHERE group_code = 'CROP' AND use_yn = 'N'"
                    + " ORDER BY code",
                String.class))
        .containsExactly(
            "APPLE",
            "CABBAGE",
            "GARLIC",
            "ONION",
            "PEAR",
            "PEPPER",
            "RICE",
            "STRAWBERRY",
            "TANGERINE");
    assertThat(
            jdbc.queryForObject(
                "SELECT group_name FROM common_code_group WHERE group_code = 'CROP'", String.class))
        .isEqualTo("품목");
  }

  private static long insertJob(JdbcTemplate jdbc, long poster, String cropCode) {
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code,"
            + " address, start_time, headcount, daily_wage, first_work_date, last_work_date,"
            + " status, created_at, updated_at) VALUES (?, '사과 수확', '47', ?, 'HARVEST',"
            + " '경북 안동시', '08:30', 2, 120000, '2031-04-01', '2031-04-01', 'OPEN', NOW(),"
            + " NOW())",
        poster,
        cropCode);
    return jdbc.queryForObject("SELECT MAX(id) FROM job_post", Long.class);
  }

  private static String cropOf(JdbcTemplate jdbc, long id) {
    return jdbc.queryForObject(
        "SELECT CONCAT(crop_code, ':', COALESCE(work_detail, 'null')) FROM job_post WHERE id = ?",
        String.class,
        id);
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
