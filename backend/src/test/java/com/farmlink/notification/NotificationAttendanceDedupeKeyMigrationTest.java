package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.HashMap;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class NotificationAttendanceDedupeKeyMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[NOT-02] V41은 AUTO_ATTENDANCE_SOON 알림의 가장 작은 id 행에만 지원 id 키를 채우고 이미 키가 있는 행·application_id NULL 행은 그대로 두며 V40 인덱스를 지운다")
  void fillsDedupeKeyAndDropsApplicationTypeIndex() {
    String url = recreateDatabase("farmlink_v41_attendance_notice");
    flyway(url, "40").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    insert(jdbc, 1, "AUTO_ATTENDANCE_SOON", 100L, null);
    insert(jdbc, 2, "AUTO_ATTENDANCE_SOON", 200L, null);
    insert(jdbc, 3, "AUTO_ATTENDANCE_SOON", 200L, null);
    insert(jdbc, 4, "JOB_CANCELED", 300L, null);
    insert(jdbc, 5, "AUTO_ATTENDANCE_SOON", null, null);
    insert(jdbc, 6, "AUTO_ATTENDANCE_SOON", 400L, "AUTO_ATTENDANCE_SOON:400");
    insert(jdbc, 7, "AUTO_ATTENDANCE_SOON", 450L, null);
    insert(jdbc, 8, "AUTO_ATTENDANCE_SOON", 450L, "AUTO_ATTENDANCE_SOON:450");
    insert(jdbc, 9, "AUTO_ATTENDANCE_SOON", 500L, "AUTO_ATTENDANCE_SOON:500");
    insert(jdbc, 10, "AUTO_ATTENDANCE_SOON", 500L, null);

    flyway(url, "41").migrate();

    Map<Long, String> keys = new HashMap<>();
    jdbc.query(
        "SELECT id, dedupe_key FROM notification ORDER BY id",
        rs -> {
          keys.put(rs.getLong("id"), rs.getString("dedupe_key"));
        });
    assertThat(keys)
        .containsEntry(1L, "AUTO_ATTENDANCE_SOON:100")
        .containsEntry(2L, "AUTO_ATTENDANCE_SOON:200")
        .containsEntry(3L, null)
        .containsEntry(4L, null)
        .containsEntry(5L, null)
        .containsEntry(6L, "AUTO_ATTENDANCE_SOON:400")
        .containsEntry(7L, null)
        .containsEntry(8L, "AUTO_ATTENDANCE_SOON:450")
        .containsEntry(9L, "AUTO_ATTENDANCE_SOON:500")
        .containsEntry(10L, null)
        .hasSize(10);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS"
                    + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notification'"
                    + " AND INDEX_NAME = 'idx_notification_application_type'",
                Long.class))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS"
                    + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notification'"
                    + " AND INDEX_NAME = 'uk_notification_dedupe_key'",
                Long.class))
        .isEqualTo(1L);
  }

  private static void insert(
      JdbcTemplate jdbc, long id, String type, Long applicationId, String dedupeKey) {
    jdbc.update(
        "INSERT INTO notification (id, member_id, type, message, job_post_id, application_id,"
            + " dedupe_key, created_at) VALUES (?, 1, ?, '문구', 1, ?, ?, NOW())",
        id,
        type,
        applicationId,
        dedupeKey);
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
