package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.farmlink.batch.config.DailyJobConfig;
import com.farmlink.batch.service.DailyBatchTasks;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class JobBatchLockOrderTest extends IntegrationTestBase {

  private static final int MYSQL_NOWAIT_LOCK_FAILED = 3572;
  private static final Duration WAIT = Duration.ofSeconds(10);
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired DailyBatchTasks dailyBatchTasks;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private final JdbcTemplate other =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), dbUsername(), dbPassword()));
  private final JdbcTemplate root =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "root", dbPassword()));

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_offer_date");
    jdbc.update("DELETE FROM job_offer");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'jblo-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] (D36) 모집 마감 배치가 id가 큰 OPEN 공고의 잠금을 기다리는 동안 id가 작은 OPEN 공고는 이미 배치가 잠그고 있고, 잠금이 풀리면 둘 다 CLOSED다")
  void closeRecruitingLocksJobsInAscendingId() throws Exception {
    long poster = MemberFixture.insert(jdbc, encoder, "jblo-c@farm.com", "USER", "ACTIVE");
    long low = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(TARGET));
    long high = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(TARGET.minusDays(1)));
    List<List<Long>> chunks =
        dailyBatchTasks.closeRecruitingChunks(TARGET, DailyJobConfig.CLOSE_RECRUITING_CHUNK_ROWS);
    assertThat(chunks).containsExactly(List.of(low, high));

    assertLowLockedWhileBatchWaitsForHigh(
        low, high, () -> dailyBatchTasks.closeRecruiting(TARGET, chunks.get(0)));

    assertThat(status(low)).isEqualTo("CLOSED");
    assertThat(status(high)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName(
      "[BAT-01] (D36) 모집 마감 배치가 id가 큰 지원의 잠금을 기다리는 동안 id가 작은 지원은 이미 배치가 잠그고 있고, 잠금이 풀리면 둘 다 CANCELED다")
  void closeRecruitingLocksApplicationsInAscendingId() throws Exception {
    long poster = MemberFixture.insert(jdbc, encoder, "jblo-c@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "jblo-w@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(TARGET));
    long highJob =
        JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(TARGET.minusDays(1)));
    long lowApplication = ApplicationFixture.insert(jdbc, highJob, worker, "APPLIED");
    long highApplication = ApplicationFixture.insert(jdbc, lowJob, worker, "APPLIED");
    List<List<Long>> chunks =
        dailyBatchTasks.closeRecruitingChunks(TARGET, DailyJobConfig.CLOSE_RECRUITING_CHUNK_ROWS);
    assertThat(chunks).containsExactly(List.of(lowJob, highJob));

    assertLowLockedWhileBatchWaitsForHigh(
        "job_application",
        lowApplication,
        highApplication,
        () -> dailyBatchTasks.closeRecruiting(TARGET, chunks.get(0)));

    assertThat(status("job_application", lowApplication)).isEqualTo("CANCELED");
    assertThat(status("job_application", highApplication)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName(
      "[BAT-01] (D36) 모집 마감 배치가 id가 큰 제안의 잠금을 기다리는 동안 id가 작은 제안은 이미 배치가 잠그고 있고, 잠금이 풀리면 둘 다 CANCELED다")
  void closeRecruitingLocksOffersInAscendingId() throws Exception {
    long poster = MemberFixture.insert(jdbc, encoder, "jblo-c@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "jblo-w@farm.com", "USER", "ACTIVE");
    long lowJob = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(TARGET));
    long highJob =
        JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(TARGET.minusDays(1)));
    long lowOffer = JobOfferFixture.insert(jdbc, highJob, null, poster, worker, "OFFERED");
    long highOffer = JobOfferFixture.insert(jdbc, lowJob, null, poster, worker, "OFFERED");
    List<List<Long>> chunks =
        dailyBatchTasks.closeRecruitingChunks(TARGET, DailyJobConfig.CLOSE_RECRUITING_CHUNK_ROWS);
    assertThat(chunks).containsExactly(List.of(lowJob, highJob));

    assertLowLockedWhileBatchWaitsForHigh(
        "job_offer",
        lowOffer,
        highOffer,
        () -> dailyBatchTasks.closeRecruiting(TARGET, chunks.get(0)));

    assertThat(status("job_offer", lowOffer)).isEqualTo("CANCELED");
    assertThat(status("job_offer", highOffer)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName(
      "[BAT-01] (D36) 공고 완료 배치가 id가 큰 CLOSED 공고의 잠금을 기다리는 동안 id가 작은 CLOSED 공고는 이미 배치가 잠그고 있고, 잠금이 풀리면 둘 다 COMPLETED다")
  void completePostsLocksJobsInAscendingId() throws Exception {
    long poster = MemberFixture.insert(jdbc, encoder, "jblo-c@farm.com", "USER", "ACTIVE");
    long low = JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, List.of(TARGET));
    long high = JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, List.of(TARGET.minusDays(1)));
    List<List<Long>> chunks =
        dailyBatchTasks.completePostsChunks(TARGET, DailyJobConfig.COMPLETE_POSTS_CHUNK_SIZE);
    assertThat(chunks).containsExactly(List.of(low, high));

    assertLowLockedWhileBatchWaitsForHigh(
        low, high, () -> dailyBatchTasks.completePosts(TARGET, chunks.get(0)));

    assertThat(status(low)).isEqualTo("COMPLETED");
    assertThat(status(high)).isEqualTo("COMPLETED");
  }

  private void assertLowLockedWhileBatchWaitsForHigh(long low, long high, Runnable batchTask)
      throws Exception {
    assertLowLockedWhileBatchWaitsForHigh("job_post", low, high, batchTask);
  }

  private void assertLowLockedWhileBatchWaitsForHigh(
      String table, long low, long high, Runnable batchTask) throws Exception {
    assertThat(low).isLessThan(high);
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<?> batch =
          tx.execute(s -> {
            jdbc.queryForObject(
                "SELECT id FROM " + table + " WHERE id = ? FOR UPDATE", Long.class, high);
            Future<?> started =
                executor.submit(() -> tx.executeWithoutResult(b -> batchTask.run()));
            await().atMost(WAIT).until(() -> started.isDone() || lockWaits() > 0);
            assertThat(started).isNotDone();

            assertThatThrownBy(() ->
                    other.queryForObject(
                        "SELECT id FROM " + table + " WHERE id = ? FOR UPDATE NOWAIT",
                        Long.class,
                        low))
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .isInstanceOf(SQLException.class)
                .hasFieldOrPropertyWithValue("errorCode", MYSQL_NOWAIT_LOCK_FAILED);
            return started;
          });
      batch.get();
    }
  }

  private int lockWaits() {
    return root.queryForObject(
        "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
  }

  private String status(long id) {
    return status("job_post", id);
  }

  private String status(String table, long id) {
    return jdbc.queryForObject("SELECT status FROM " + table + " WHERE id = ?", String.class, id);
  }
}
