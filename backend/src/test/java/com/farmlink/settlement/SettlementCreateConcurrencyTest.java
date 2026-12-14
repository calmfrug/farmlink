package com.farmlink.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.settlement.service.SettlementService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class SettlementCreateConcurrencyTest extends IntegrationTestBase {

  private static final int THREADS = 100;

  @Autowired SettlementService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'sc-%@farm.com'");
  }

  @Test
  @DisplayName("[PAY-01] 정산이 없는 지원에 createFor를 동시에 100번 호출하면 행은 1개이고 500 오류가 없다")
  void hundredCalls() throws Exception {
    LocalDate day = LocalDate.of(2031, 4, 1);
    long posterId = MemberFixture.insert(jdbc, encoder, "sc-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "sc-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(day));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, day, "POSTER");

    CountDownLatch start = new CountDownLatch(1);
    Set<Long> ids = new HashSet<>();
    try (var executor = Executors.newFixedThreadPool(THREADS)) {
      List<Future<Long>> futures = new ArrayList<>();
      for (int i = 0; i < THREADS; i++) {
        futures.add(
            executor.submit(() -> {
              start.await();
              return service.createFor(applicationId).orElseThrow().id();
            }));
      }
      start.countDown();
      for (var f : futures) ids.add(f.get());
    }

    assertThat(ids).hasSize(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }
}
