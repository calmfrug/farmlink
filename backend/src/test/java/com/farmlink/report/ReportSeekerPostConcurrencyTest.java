package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.support.DeadlockWatchConfig;
import com.farmlink.support.DeadlockWatchExtension;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

@Import(DeadlockWatchConfig.class)
@ExtendWith(DeadlockWatchExtension.class)
class ReportSeekerPostConcurrencyTest extends IntegrationTestBase {

  @Autowired ReportService reportService;
  @Autowired SeekerPostService seekerPostService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long reporterId;
  private long authorId;
  private long adminId;
  private long seekerPostId;

  @BeforeEach
  void setUp() {
    reporterId = MemberFixture.insert(jdbc, encoder, "rsc-reporter@farm.com", "USER", "ACTIVE");
    authorId = MemberFixture.insert(jdbc, encoder, "rsc-author@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "rsc-admin@farm.com", "ADMIN", "ACTIVE");
    seekerPostId =
        SeekerPostFixture.insert(
            jdbc,
            authorId,
            "OPEN",
            LocalDateTime.now().minusDays(1),
            List.of(LocalDate.now().plusDays(5)));
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM report");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rsc-%@farm.com'");
  }

  @RepeatedTest(10)
  @DisplayName(
      "[RPT-04] 구직 글 신고 접수와 관리자의 구직 글 내리기를 동시에 보내면 교착이 없고 내리기가 먼저면 신고는 400(field seekerPostId), 신고가 먼저면 둘 다 성공한다")
  void reportAndHideRace() throws Exception {
    ReportCreateRequest request =
        new ReportCreateRequest(authorId, "BAD_POST", "부적절한 글이라 신고합니다.", null, null, seekerPostId);
    CountDownLatch start = new CountDownLatch(1);
    Future<Boolean> reported;
    Future<Boolean> hidden;
    try (var executor = Executors.newFixedThreadPool(2)) {
      reported =
          executor.submit(() -> {
            start.await();
            try {
              reportService.create(reporterId, request);
              return true;
            } catch (BusinessException e) {
              assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_INPUT);
              assertThat(e.fieldErrors()).extracting("field").containsExactly("seekerPostId");
              return false;
            }
          });
      hidden =
          executor.submit(() -> {
            start.await();
            seekerPostService.hide(seekerPostId, new ReasonRequest("허위 내용입니다."), adminId);
            return true;
          });
      start.countDown();
      assertThat(hidden.get()).isTrue();
      boolean reportSucceeded = reported.get();

      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM report WHERE seeker_post_id = ?",
                  Integer.class,
                  seekerPostId))
          .isEqualTo(reportSucceeded ? 1 : 0);
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM seeker_post WHERE id = ?", String.class, seekerPostId))
        .isEqualTo("HIDDEN");
  }
}
