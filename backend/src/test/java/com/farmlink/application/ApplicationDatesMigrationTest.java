package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ApplicationDatesMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[APP-02] V21까지 적용한 DB에 V22를 적용하면 지원·제안마다 모든 작업일이 날짜 행으로 생기고 날짜별 수락 인원이 수락 상태 지원 수가 되며 job_post.accepted_count가 사라지고 daily_stat이 인일로 바뀐다")
  void backfillsDatesAndCounts() {
    String url = recreateDatabase("farmlink_v22");
    flyway(url, "21").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    long poster = member(jdbc, "v22-poster@farm.com");
    long accepted = member(jdbc, "v22-a@farm.com");
    long completed = member(jdbc, "v22-b@farm.com");
    long canceled = member(jdbc, "v22-c@farm.com");
    long seeker = member(jdbc, "v22-d@farm.com");
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address,"
            + " start_time, end_time, headcount, accepted_count, daily_wage, first_work_date,"
            + " last_work_date, status, created_at, updated_at) VALUES (?, '사과 수확', '47',"
            + " 'APPLE', 'HARVEST', '경북 안동시', '08:00', '17:00', 2, 2, 120000, '2031-04-01',"
            + " '2031-04-03', 'CLOSED', NOW(), NOW())",
        poster);
    long job = jdbc.queryForObject("SELECT MAX(id) FROM job_post", Long.class);
    for (String date : List.of("2031-04-01", "2031-04-02", "2031-04-03")) {
      jdbc.update("INSERT INTO job_post_date (job_post_id, work_date) VALUES (?, ?)", job, date);
    }
    application(jdbc, job, accepted, "ACCEPTED");
    application(jdbc, job, completed, "COMPLETED");
    application(jdbc, job, canceled, "CANCELED");
    jdbc.update(
        "INSERT INTO seeker_post (member_id, title, region_code, desired_wage,"
            + " first_available_date, last_available_date, created_at, updated_at) VALUES (?,"
            + " '구직', '47', 100000, '2031-04-01', '2031-04-03', NOW(), NOW())",
        seeker);
    long seekerPost = jdbc.queryForObject("SELECT MAX(id) FROM seeker_post", Long.class);
    jdbc.update(
        "INSERT INTO job_offer (job_post_id, seeker_post_id, poster_id, worker_id, status,"
            + " offered_at) VALUES (?, ?, ?, ?, 'OFFERED', NOW())",
        job,
        seekerPost,
        poster,
        seeker);
    jdbc.update(
        "INSERT INTO daily_stat (stat_date, region_code, posted_count, headcount_sum,"
            + " accepted_count) VALUES ('2031-04-01', '47', 1, 2, 2)");

    flyway(url, "22").migrate();

    assertThat(
            jdbc.queryForList(
                "SELECT COUNT(*) FROM job_application_date GROUP BY application_id", Integer.class))
        .containsExactly(3, 3, 3);
    assertThat(
            jdbc.queryForList(
                "SELECT COUNT(*) FROM job_offer_date GROUP BY offer_id", Integer.class))
        .containsExactly(3);
    assertThat(
            jdbc.queryForList(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ?",
                Integer.class,
                job))
        .containsExactly(2, 2, 2);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()"
                    + " AND table_name = 'job_post' AND column_name = 'accepted_count'",
                Integer.class))
        .isZero();
    Map<String, Object> stat =
        jdbc.queryForMap("SELECT headcount_sum, accepted_count FROM daily_stat");
    assertThat(stat).containsEntry("headcount_sum", 6).containsEntry("accepted_count", 6);
  }

  private static long member(JdbcTemplate jdbc, String email) {
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES (?, 'x', '김농부', '010-1234-5678', 'USER',"
            + " 'ACTIVE', 'SPROUT', NOW(), NOW())",
        email);
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
  }

  private static void application(JdbcTemplate jdbc, long job, long worker, String status) {
    jdbc.update(
        "INSERT INTO job_application (job_post_id, applicant_id, status, applied_at) VALUES"
            + " (?, ?, ?, NOW())",
        job,
        worker,
        status);
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
