package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.DeadlockWatchConfig;
import com.farmlink.support.DeadlockWatchExtension;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

@Import(DeadlockWatchConfig.class)
@ExtendWith(DeadlockWatchExtension.class)
class ReportSeekerPostBlindConcurrencyTest extends IntegrationTestBase {

  private static final long GATE_SECONDS = 20;

  @Autowired ReportService reportService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM report");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rsbc-%@farm.com'");
  }

  @RepeatedTest(20)
  @DisplayName(
      "[RPT-08] OPEN 구직 글에 서로 다른 신고자 3명이 신고 3건을 동시에 보내면 교착 없이 모두 접수되고 blinded_at이 채워지며 SEEKER_POST_BLINDED는 1건이다")
  void concurrentReportsBlindOnce() throws Exception {
    cleanUp();
    long authorId = MemberFixture.insert(jdbc, encoder, "rsbc-author@farm.com", "USER", "ACTIVE");
    long postId =
        SeekerPostFixture.insert(
            jdbc,
            authorId,
            "OPEN",
            LocalDateTime.now().minusDays(1),
            List.of(LocalDate.now().plusDays(5)));
    List<Long> reporters = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      reporters.add(
          MemberFixture.insert(jdbc, encoder, "rsbc-r" + i + "@farm.com", "USER", "ACTIVE"));
    }
    CountDownLatch start = new CountDownLatch(1);

    try (var executor = Executors.newFixedThreadPool(3)) {
      List<Future<?>> futures = new ArrayList<>();
      for (long reporterId : reporters) {
        futures.add(
            executor.submit(() -> {
              start.await();
              return reportService.create(
                  reporterId,
                  new ReportCreateRequest(
                      authorId, "BAD_POST", "부적절한 글이라 신고합니다.", null, null, postId));
            }));
      }
      start.countDown();
      for (Future<?> future : futures) {
        future.get(GATE_SECONDS, TimeUnit.SECONDS);
      }
    }

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM report", Integer.class)).isEqualTo(3);
    assertThat(
            jdbc.queryForObject(
                "SELECT blinded_at FROM seeker_post WHERE id = ?", LocalDateTime.class, postId))
        .isNotNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'SEEKER_POST_BLINDED'",
                Integer.class))
        .isEqualTo(1);
  }
}
