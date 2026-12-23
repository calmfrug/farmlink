package com.farmlink.perf;

import static org.awaitility.Awaitility.await;

import com.farmlink.job.domain.JobCursor;
import com.farmlink.job.domain.JobSort;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

final class PerfData {

  static final int DEFAULT_POSTS = 10_000;
  static final int DEFAULT_DISPUTES = 3_000;
  static final int DEFAULT_WORKERS = 4_000;

  private static final String POOL_SIZE = "SELECT @@innodb_buffer_pool_size";
  private static final long EMPTY_POOL_BYTES = 8L << 20;
  private static final String RESIZE_STATUS =
      "SELECT variable_value FROM performance_schema.global_status"
          + " WHERE variable_name = 'Innodb_buffer_pool_resize_status'";

  private PerfData() {}

  static void seedPosts(Connection c, int posts, int workers) throws SQLException, IOException {
    String jobPosts =
        new ClassPathResource("db/perf/job_post_10k.sql")
            .getContentAsString(StandardCharsets.UTF_8)
            .replace(
                "cte_max_recursion_depth = 10000",
                "cte_max_recursion_depth = " + Math.max(posts, workers))
            .replace("WHERE n < 10000)", "WHERE n < " + posts + ")")
            .replace("WHERE n < 4000)", "WHERE n < " + Math.max(1, workers) + ")")
            .replace("(10000 - n)", "(" + posts + " - n)");
    ScriptUtils.executeSqlScript(
        c, new ByteArrayResource(jobPosts.getBytes(StandardCharsets.UTF_8)));
  }

  static void seed(Connection c, int posts, int disputes) throws SQLException, IOException {
    seedPosts(c, posts, DEFAULT_WORKERS);
    ScriptUtils.executeSqlScript(c, new ClassPathResource("db/perf/member_50k.sql"));
    try (Statement s = c.createStatement()) {
      s.execute("SET @disputes = " + disputes);
      s.execute("UPDATE grade_policy SET updated_at = NOW() - INTERVAL 1 YEAR");
    }
    for (String script : List.of("grade_penalty.sql", "hot_member.sql")) {
      ScriptUtils.executeSqlScript(c, new ClassPathResource("db/perf/" + script));
    }
  }

  static LocalDate today(Connection c) throws SQLException {
    return LocalDate.parse(one(c, "SELECT CURDATE()"));
  }

  static void emptyBufferPool(Connection c) throws SQLException {
    long size = Long.parseLong(one(c, POOL_SIZE));
    resizeBufferPool(c, EMPTY_POOL_BYTES);
    try (Statement statement = c.createStatement()) {
      statement.execute("SET GLOBAL innodb_old_blocks_time = 0");
      one(c, "SELECT COUNT(*) FROM notification FORCE INDEX (PRIMARY) WHERE message <> ''");
      statement.execute("SET GLOBAL innodb_old_blocks_time = DEFAULT");
    }
    resizeBufferPool(c, size);
  }

  private static void resizeBufferPool(Connection c, long bytes) throws SQLException {
    try (Statement statement = c.createStatement()) {
      statement.execute("SET GLOBAL innodb_buffer_pool_size = " + bytes);
    }
    await()
        .atMost(Duration.ofMinutes(2))
        .pollInterval(Duration.ofMillis(20))
        .until(() ->
            Long.parseLong(one(c, POOL_SIZE)) == bytes
                && one(c, RESIZE_STATUS).startsWith("Completed"));
  }

  private static String one(Connection c, String sql) throws SQLException {
    try (Statement s = c.createStatement();
        ResultSet rs = s.executeQuery(sql)) {
      rs.next();
      return rs.getString(1);
    }
  }

  static JobCursor scanEnd(Connection c, JobSort sort) throws SQLException {
    String order = sort.orderBy();
    String reversed = order.replace("DESC", "TEMP").replace("ASC", "DESC").replace("TEMP", "ASC");
    try (Statement s = c.createStatement();
        ResultSet rs =
            s.executeQuery(
                "SELECT j.id, j.created_at, j.daily_wage, j.first_work_date FROM (SELECT j.id FROM"
                    + " job_post j WHERE j.status = 'OPEN' ORDER BY "
                    + order
                    + " LIMIT 20000) x JOIN job_post j ON j.id = x.id ORDER BY "
                    + reversed
                    + " LIMIT 1")) {
      rs.next();
      Object key =
          switch (sort) {
            case latest -> rs.getObject(2, LocalDateTime.class);
            case wageDesc -> rs.getInt(3);
            case workDateAsc -> rs.getObject(4, LocalDate.class);
            case distanceAsc -> throw new IllegalArgumentException("거리순에는 살필 끝이 없다.");
          };
      return new JobCursor(sort, key, rs.getLong(1));
    }
  }
}
