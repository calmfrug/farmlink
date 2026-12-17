package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JobOfferSeekerPostMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[SEK-07] V36까지 적용한 DB에 구직 글 제안이 있을 때 V37을 적용하면 기존 제안의 seeker_post_id가 그대로이고 NULL 제안을 INSERT할 수 있다")
  void keepsExistingSeekerPostIdAndAllowsNull() {
    String url = recreateDatabase("farmlink_v37");
    flyway(url, "36").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    long posterId = member(jdbc, "v37-poster@farm.com");
    long workerId = member(jdbc, "v37-worker@farm.com");
    long otherWorkerId = member(jdbc, "v37-other@farm.com");
    jdbc.update(
        "INSERT INTO seeker_post (member_id, title, region_code, desired_wage,"
            + " first_available_date, last_available_date, created_at, updated_at) VALUES (?,"
            + " '구직', '47', 100000, '2031-04-01', '2031-04-03', NOW(), NOW())",
        workerId);
    long seekerPostId = jdbc.queryForObject("SELECT MAX(id) FROM seeker_post", Long.class);
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address,"
            + " start_time, headcount, daily_wage, first_work_date, last_work_date, status,"
            + " created_at, updated_at) VALUES (?, '사과 수확', '47', 'FRUIT', 'HARVEST',"
            + " '경북 안동시', '08:00', 2, 120000, '2031-04-01', '2031-04-03', 'OPEN', NOW(),"
            + " NOW())",
        posterId);
    long jobPostId = jdbc.queryForObject("SELECT MAX(id) FROM job_post", Long.class);
    jdbc.update(
        "INSERT INTO job_offer (job_post_id, seeker_post_id, poster_id, worker_id, status,"
            + " offered_at) VALUES (?, ?, ?, ?, 'OFFERED', NOW())",
        jobPostId,
        seekerPostId,
        posterId,
        workerId);

    flyway(url, "37").migrate();

    assertThat(jdbc.queryForObject("SELECT seeker_post_id FROM job_offer", Long.class))
        .isEqualTo(seekerPostId);

    jdbc.update(
        "INSERT INTO job_offer (job_post_id, seeker_post_id, poster_id, worker_id, status,"
            + " offered_at) VALUES (?, NULL, ?, ?, 'OFFERED', NOW())",
        jobPostId,
        posterId,
        otherWorkerId);

    assertThat(
            jdbc.queryForObject(
                "SELECT seeker_post_id FROM job_offer WHERE worker_id = ?",
                Long.class,
                otherWorkerId))
        .isNull();
  }

  private static long member(JdbcTemplate jdbc, String email) {
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES (?, 'x', '김농부', '010-1234-5678', 'USER',"
            + " 'ACTIVE', 'SPROUT', NOW(), NOW())",
        email);
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
