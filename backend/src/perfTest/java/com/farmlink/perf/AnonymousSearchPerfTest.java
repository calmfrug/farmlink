package com.farmlink.perf;

import com.farmlink.common.dto.CountedCursorPage;
import com.farmlink.common.dto.CursorRequest;
import com.farmlink.job.dto.JobDateCountRequest;
import com.farmlink.job.dto.JobSearchRequest;
import com.farmlink.job.dto.JobSummary;
import com.farmlink.job.service.JobService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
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
class AnonymousSearchPerfTest {

  private static final int POSTS = 50_000;
  private static final int WARM_UP = 5;
  private static final int RUNS = 30;
  private static final int WINDOW_DAYS = 41;
  private static final String KEYWORD = "일손";
  private static final String SENTENCES =
      "사과 수확 일손을 구합니다. 아침 7시에 마을회관 앞으로 오시면 밭까지 차로 모십니다. "
          + "하루 8시간 일하고 점심과 새참을 드립니다. 비가 오면 전날 저녁에 미리 연락드리고 날짜를 옮깁니다. "
          + "장갑과 모자는 준비해 두었고 편한 신발만 신고 오세요. 앞으로 3명 더 모집하며 처음 오신 분도 천천히 알려 드립니다. ";

  @Autowired DataSource dataSource;
  @Autowired JdbcTemplate jdbc;
  @Autowired JobService service;

  private final StringBuilder out =
      new StringBuilder("length\tcase\tviewer\tp50 ms\tp95 ms\tfound\tresult hash\n");

  @Test
  @DisplayName("비로그인 검색 측정: 설명 약 130자와 2,000자에서 목록과 날짜별 공고 수를 비로그인과 로그인으로 읽는다")
  void measure() throws Exception {
    LocalDate today;
    try (Connection c = dataSource.getConnection()) {
      PerfData.seedPosts(c, POSTS, 1);
      today = PerfData.today(c);
    }
    jdbc.update(
        "UPDATE member SET name = CONCAT(ELT(id % 5 + 1, '김', '이', '박', '최', '정'),"
            + " ELT(id % 7 + 1, '영수', '순자', '정희', '농부', '미경', '동현', '옥분'))"
            + " WHERE email LIKE 'perf-poster%'");
    long viewerId =
        jdbc.queryForObject(
            "SELECT id FROM member WHERE email = 'perf-worker1@perf.local'", Long.class);
    Map<String, Function<Long, Object>> cases = new LinkedHashMap<>();
    cases.put("list", viewer -> search(viewer, null));
    cases.put("list, minWage 145000", viewer -> search(viewer, 145_000));
    cases.put("date counts", viewer -> countByDate(viewer, today));
    for (int length : new int[] {130, 2000}) {
      jdbc.update(
          "UPDATE job_post SET description = LEFT(CONCAT('공고 ', id, '. ', REPEAT(?, 20)), ?)",
          SENTENCES,
          length);
      jdbc.execute("OPTIMIZE TABLE job_post");
      jdbc.execute("ANALYZE TABLE job_post");
      cases.forEach((name, read) -> {
        write(length, name, "anonymous", () -> read.apply(null));
        write(length, name, "member", () -> read.apply(viewerId));
      });
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-anonymous-search"));
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("anonymous-search.tsv"), out.toString());
  }

  private Object search(Long viewerId, Integer minWage) {
    JobSearchRequest request =
        new JobSearchRequest(
            KEYWORD, null, null, null, null, null, null, minWage, null, null, null, null, null);
    return service.search(request, viewerId, new CursorRequest(null, null));
  }

  private Object countByDate(Long viewerId, LocalDate today) {
    return service.countByDate(
        new JobDateCountRequest(
            today,
            today.plusDays(WINDOW_DAYS),
            KEYWORD,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null),
        viewerId);
  }

  private void write(int length, String name, String viewer, Supplier<Object> read) {
    for (int i = 0; i < WARM_UP; i++) {
      read.get();
    }
    long[] nanos = new long[RUNS];
    Object result = null;
    for (int i = 0; i < RUNS; i++) {
      long start = System.nanoTime();
      result = read.get();
      nanos[i] = System.nanoTime() - start;
    }
    Arrays.sort(nanos);
    out.append(
        "%d\t%s\t%s\t%.2f\t%.2f\t%s\t%08x%n"
            .formatted(
                length,
                name,
                viewer,
                nanos[RUNS / 2] / 1e6,
                nanos[RUNS * 95 / 100] / 1e6,
                found(result),
                key(result).hashCode()));
  }

  private static String key(Object result) {
    return result instanceof CountedCursorPage<?> page
        ? page.totalElements()
            + page.content().stream().map(job -> ((JobSummary) job).id()).toList().toString()
        : result.toString();
  }

  private static long found(Object result) {
    return result instanceof CountedCursorPage<?> page
        ? page.totalElements()
        : ((List<?>) result).size();
  }
}
