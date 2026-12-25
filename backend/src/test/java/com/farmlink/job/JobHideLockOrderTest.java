package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.job.service.JobService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class JobHideLockOrderTest extends IntegrationTestBase {

  private static final Duration WAIT = Duration.ofSeconds(10);

  @Autowired JobService jobService;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private final JdbcTemplate other =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), dbUsername(), dbPassword()));
  private final JdbcTemplate root =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "root", dbPassword()));

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'hlo-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[JOB-04] 이의 판정처럼 job_post를 쥐고 관리자 member를 FOR SHARE로 읽으려는 요청, 같은 관리자의 내리기, 그 관리자 행을 FOR UPDATE로 잠그는 요청이 겹쳐도 교착 없이 셋 다 끝나고 공고는 HIDDEN이다")
  void hideWaitsWithoutHoldingAdminRow() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "hlo-poster@farm.com", "USER", "ACTIVE");
    long adminId = MemberFixture.insert(jdbc, encoder, "hlo-admin@farm.com", "ADMIN", "ACTIVE");
    LocalDate workDate = LocalDate.now().plusDays(30);
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    TransactionTemplate tx = new TransactionTemplate(transactionManager);

    try (var executor = Executors.newFixedThreadPool(2)) {
      List<Future<?>> requests =
          tx.execute(s -> {
            jdbc.queryForObject(
                "SELECT id FROM job_post WHERE id = ? FOR UPDATE", Long.class, jobId);
            Future<?> hide =
                executor.submit(
                    () -> jobService.hide(jobId, new ReasonRequest("사기 공고로 확인했습니다."), adminId));
            await().atMost(WAIT).until(() -> hide.isDone() || lockWaits() > 0);
            assertThat(hide).isNotDone();
            Future<?> adminWrite =
                executor.submit(() ->
                    other.queryForObject(
                        "SELECT id FROM member WHERE id = ? FOR UPDATE", Long.class, adminId));
            await().atMost(WAIT).until(() -> adminWrite.isDone() || lockWaits() > 1);
            jdbc.queryForObject(
                "SELECT id FROM member WHERE id = ? FOR SHARE", Long.class, adminId);
            return List.of(hide, adminWrite);
          });
      for (Future<?> request : requests) {
        request.get(10, TimeUnit.SECONDS);
      }
    }

    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("HIDDEN");
  }

  private int lockWaits() {
    return root.queryForObject(
        "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
  }
}
