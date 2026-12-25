package com.farmlink.perf;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.Arrays;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(
    properties = {
      "ADMIN_EMAIL=",
      "ADMIN_PASSWORD=",
      "spring.datasource.url=${PERF_JDBC_URL:}",
      "spring.datasource.username=root",
      "spring.datasource.password=root",
      "farmlink.upload-dir=build/perf-uploads"
    })
class JobDetailPerfTest {

  private static final int WARM_UP = 1000;
  private static final int REQUESTS = 2000;

  @Autowired DataSource dataSource;
  @Autowired JdbcTemplate jdbc;
  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("공고 상세 측정: 좌표가 있는 공고를 차례로 조회하며 요청마다 나간 SELECT 수와 시간을 낸다")
  void measureDetail() throws Exception {
    try (Connection c = dataSource.getConnection()) {
      PerfData.seedPosts(c, 10_000, PerfData.DEFAULT_WORKERS);
    }
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM job_post WHERE status = 'OPEN' AND latitude IS NOT NULL"
                + " AND blinded_at IS NULL ORDER BY id LIMIT 1000",
            Long.class);
    for (int i = 0; i < WARM_UP; i++) {
      read(ids.get(i % ids.size()));
    }
    long before = selects();
    long[] nanos = new long[REQUESTS];
    for (int i = 0; i < REQUESTS; i++) {
      long start = System.nanoTime();
      read(ids.get(i % ids.size()));
      nanos[i] = System.nanoTime() - start;
    }
    double perRequest = (selects() - before) / (double) REQUESTS;
    Arrays.sort(nanos);
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-scan"));
    Files.createDirectories(dir);
    Files.writeString(
        dir.resolve("job-detail.tsv"),
        "selects/request\tp50 ms\tp95 ms\n%.2f\t%.2f\t%.2f\n"
            .formatted(
                perRequest,
                nanos[REQUESTS / 2] / 1_000_000.0,
                nanos[REQUESTS * 95 / 100] / 1_000_000.0));
  }

  private void read(long id) throws Exception {
    mockMvc.perform(get("/api/jobs/{id}", id)).andExpect(status().isOk());
  }

  private long selects() {
    return jdbc.queryForObject(
        "SHOW GLOBAL STATUS LIKE 'Com_select'", (rs, rowNum) -> rs.getLong("Value"));
  }
}
