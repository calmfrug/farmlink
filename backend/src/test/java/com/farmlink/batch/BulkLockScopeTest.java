package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.member.domain.MemberGradeLock;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.seeker.domain.JobOffer;
import com.farmlink.seeker.mapper.JobOfferMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class BulkLockScopeTest extends IntegrationTestBase {

  private static final int ROWS = 100;
  private static final int UNRELATED = 50;

  @Autowired JobMapper jobMapper;
  @Autowired ApplicationMapper applicationMapper;
  @Autowired JobOfferMapper jobOfferMapper;
  @Autowired MemberMapper memberMapper;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_offer_date");
    jdbc.update("DELETE FROM job_offer");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'bls-%@farm.com'");
  }

  @Test
  @DisplayName("[BAT-01] 공고 대부분을 한 문장으로 잠글 때 대상이 아닌 공고가 잠겨 있어도 기다리지 않고 대상만 id 오름차순으로 잠근다")
  void postLockIgnoresUnrelatedRows() throws SQLException {
    List<Long> ids = insertPosts(member("bls-poster@farm.com"));

    assertLocksOnlyTargets(
        "job_post",
        ids,
        targets -> jobMapper.findPostsForUpdate(targets).stream().map(JobPost::getId).toList());
  }

  @Test
  @DisplayName("[BAT-01] [MEM-06] 지원 대부분을 한 문장으로 잠글 때 대상이 아닌 지원이 잠겨 있어도 기다리지 않고 대상만 id 오름차순으로 잠근다")
  void applicationLockIgnoresUnrelatedRows() throws SQLException {
    long worker = member("bls-worker@farm.com");
    List<Long> ids =
        insertPosts(member("bls-poster@farm.com")).stream()
            .map(job -> ApplicationFixture.insert(jdbc, job, worker, "APPLIED"))
            .toList();

    assertLocksOnlyTargets(
        "job_application",
        ids,
        targets ->
            applicationMapper.findByIdsForUpdate(targets).stream()
                .map(JobApplication::getId)
                .toList());
  }

  @Test
  @DisplayName("[BAT-01] [SEK-03] 제안 대부분을 한 문장으로 잠글 때 대상이 아닌 제안이 잠겨 있어도 기다리지 않고 대상만 id 오름차순으로 잠근다")
  void offerLockIgnoresUnrelatedRows() throws SQLException {
    long poster = member("bls-poster@farm.com");
    long worker = member("bls-worker@farm.com");
    List<Long> ids =
        insertPosts(poster).stream()
            .map(job -> JobOfferFixture.insert(jdbc, job, null, poster, worker, "OFFERED"))
            .toList();

    assertLocksOnlyTargets(
        "job_offer",
        ids,
        targets ->
            jobOfferMapper.findByIdsForUpdate(targets).stream().map(JobOffer::getId).toList());
  }

  @Test
  @DisplayName("[BAT-01] 회원 대부분을 한 문장으로 잠글 때 대상이 아닌 회원이 잠겨 있어도 기다리지 않고 대상만 id 오름차순으로 잠근다")
  void memberLockIgnoresUnrelatedRows() throws SQLException {
    MemberFixture.insertMany(jdbc, "bls-", ROWS, "ACTIVE");
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM member WHERE email LIKE 'bls-%@farm.com' ORDER BY id", Long.class);

    assertLocksOnlyTargets(
        "member",
        ids,
        targets ->
            memberMapper.lockRowsForUpdateOrderById(targets).stream()
                .map(MemberGradeLock::id)
                .toList());
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
  }

  private List<Long> insertPosts(long poster) {
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < ROWS; i++) {
      ids.add(JobFixture.insert(jdbc, poster, "OPEN"));
    }
    return ids;
  }

  private void assertLocksOnlyTargets(
      String table, List<Long> ids, Function<List<Long>, List<Long>> lock) throws SQLException {
    assertThat(ids).hasSize(ROWS);
    long unrelated = ids.get(UNRELATED);
    List<Long> targets = ids.stream().filter(id -> id != unrelated).toList();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class))
        .as("잠글 행이 테이블의 절반을 넘어야 힌트가 없을 때 전체를 훑는다")
        .isLessThan(targets.size() * 2);
    jdbc.execute("ANALYZE TABLE " + table);

    try (Connection other = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword())) {
      other.setAutoCommit(false);
      try (var statement = other.createStatement()) {
        statement.executeQuery(
            "SELECT id FROM " + table + " WHERE id = " + unrelated + " FOR UPDATE");

        List<Long> locked =
            new TransactionTemplate(transactionManager).execute(tx -> lock.apply(targets));

        assertThat(locked).isEqualTo(targets);
      } finally {
        other.rollback();
      }
    }
  }
}
