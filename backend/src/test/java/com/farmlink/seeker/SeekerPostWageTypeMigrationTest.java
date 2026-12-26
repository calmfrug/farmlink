package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class SeekerPostWageTypeMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[SEK-01] V64까지 적용한 DB에 구직 글이 있을 때 V65를 적용하면 그 글은 DAILY이고, 금액 CHECK가 방식마다 다른 범위로 걸린다")
  void keepsExistingPostAsDailyAndChecksRangeByType() {
    String url = recreateDatabase("farmlink_v65");
    flyway(url, "64").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v65@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    jdbc.update(
        "INSERT INTO seeker_post (member_id, title, region_code, desired_wage,"
            + " first_available_date, last_available_date, created_at, updated_at)"
            + " SELECT MAX(id), '구직', '47', 1000000, '2031-04-01', '2031-04-03', NOW(), NOW()"
            + " FROM member");

    flyway(url, "65").migrate();

    assertThat(jdbc.queryForMap("SELECT desired_wage, desired_wage_type FROM seeker_post"))
        .containsEntry("desired_wage", 1_000_000)
        .containsEntry("desired_wage_type", "DAILY");
    assertThat(setWage(jdbc, "HOURLY", 5_000)).isEqualTo(1);
    assertThat(setWage(jdbc, "HOURLY", 100_000)).isEqualTo(1);
    assertThat(setWage(jdbc, "DAILY", 10_000)).isEqualTo(1);
    assertRejected(jdbc, "HOURLY", 4_999);
    assertRejected(jdbc, "HOURLY", 100_001);
    assertRejected(jdbc, "DAILY", 9_999);
    assertRejected(jdbc, "DAILY", 1_000_001);
    assertRejected(jdbc, "MONTHLY", 50_000);
  }

  private static int setWage(JdbcTemplate jdbc, String type, int wage) {
    return jdbc.update(
        "UPDATE seeker_post SET desired_wage_type = ?, desired_wage = ?", type, wage);
  }

  private static void assertRejected(JdbcTemplate jdbc, String type, int wage) {
    assertThatThrownBy(() -> setWage(jdbc, type, wage))
        .hasMessageContaining("ck_seeker_post_desired_wage");
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
