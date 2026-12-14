package com.farmlink.review;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.review.dto.ReviewRequest;
import com.farmlink.review.service.ReviewService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class ReviewCreateConcurrencyTest extends IntegrationTestBase {

  private static final int THREADS = 100;

  @Autowired ReviewService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM review");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[REV-01] 같은 COMPLETED 지원에 같은 작업자가 평가 100건을 동시에 보내면 성공 1, DUPLICATE 99이고 review 행은 1개다")
  void hundredConcurrentReviews() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "rc-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "rc-worker@farm.com", "USER", "ACTIVE");
    LocalDate finished = LocalDate.now().minusDays(1);
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now().minusDays(3)));
    long applicationId =
        ApplicationFixture.insertFinished(
            jdbc, jobId, workerId, "COMPLETED", finished.atTime(18, 0));

    CountDownLatch start = new CountDownLatch(1);
    int succeeded = 0;
    int duplicate = 0;
    try (var executor = Executors.newFixedThreadPool(THREADS)) {
      List<Future<Boolean>> futures = new ArrayList<>();
      for (int i = 0; i < THREADS; i++) {
        futures.add(
            executor.submit(() -> {
              start.await();
              try {
                service.create(applicationId, workerId, new ReviewRequest(5, null));
                return true;
              } catch (BusinessException e) {
                assertThat(e.errorCode()).isEqualTo(ErrorCode.DUPLICATE);
                return false;
              }
            }));
      }
      start.countDown();
      for (var f : futures) {
        if (f.get()) succeeded++;
        else duplicate++;
      }
    }

    assertThat(succeeded).isEqualTo(1);
    assertThat(duplicate).isEqualTo(THREADS - 1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM review WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }
}
