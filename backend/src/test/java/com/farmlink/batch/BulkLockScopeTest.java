package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.PendingSchedule;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.member.domain.MemberGradeLock;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.notification.mapper.NotificationMapper;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.seeker.domain.JobOffer;
import com.farmlink.seeker.mapper.JobOfferMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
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
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);

  @Autowired JobMapper jobMapper;
  @Autowired ApplicationMapper applicationMapper;
  @Autowired JobOfferMapper jobOfferMapper;
  @Autowired MemberMapper memberMapper;
  @Autowired NotificationMapper notificationMapper;
  @Autowired NotificationOutboxMapper notificationOutboxMapper;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification_outbox WHERE member_id = 900000001");
    jdbc.update("DELETE FROM notification WHERE member_id = 900000001");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM work_schedule");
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
  @DisplayName("[APP-07] 지원 대부분을 한 문장으로 SKIP LOCKED로 잠글 때 대상이 아닌 지원이 잠겨 있어도 대상만 모두 id 오름차순으로 잠근다")
  void availableApplicationLockIgnoresUnrelatedRows() throws SQLException {
    long worker = member("bls-worker@farm.com");
    List<Long> ids =
        insertPosts(member("bls-poster@farm.com")).stream()
            .map(job -> ApplicationFixture.insert(jdbc, job, worker, "APPLIED"))
            .toList();

    assertLocksOnlyTargets(
        "job_application",
        ids,
        targets ->
            applicationMapper.findAvailableByIdsForUpdate(targets).stream()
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
            memberMapper.lockGradeRowsForUpdate(targets).stream()
                .map(MemberGradeLock::id)
                .toList());
  }

  @Test
  @DisplayName(
      "[BAT-01] 회원 대부분을 한 문장으로 FOR SHARE로 잠글 때 대상이 아닌 회원이 잠겨 있어도 기다리지 않고 대상만 id 오름차순으로 잠근다")
  void memberShareLockIgnoresUnrelatedRows() throws SQLException {
    MemberFixture.insertMany(jdbc, "bls-", ROWS, "ACTIVE");
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM member WHERE email LIKE 'bls-%@farm.com' ORDER BY id", Long.class);

    assertLocksOnlyTargets(
        "member",
        ids,
        targets ->
            memberMapper.lockRowsForShareOrderById(targets).stream().map(MemberLock::id).toList());
  }

  @Test
  @DisplayName(
      "[APP-05] 회원 대부분을 한 문장으로 FOR UPDATE로 잠글 때 대상이 아닌 회원이 잠겨 있어도 기다리지 않고 대상만 id 오름차순으로 잠근다")
  void memberUpdateLockIgnoresUnrelatedRows() throws SQLException {
    MemberFixture.insertMany(jdbc, "bls-", ROWS, "ACTIVE");
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM member WHERE email LIKE 'bls-%@farm.com' ORDER BY id", Long.class);

    assertLocksOnlyTargets(
        "member",
        ids,
        targets ->
            memberMapper.lockRowsForUpdateOrderById(targets).stream().map(MemberLock::id).toList());
  }

  @Test
  @DisplayName("[BAT-01] 근무 대부분을 한 문장으로 잠글 때 대상이 아닌 근무가 잠겨 있어도 기다리지 않고 대상만 id 오름차순으로 잠근다")
  void scheduleLockIgnoresUnrelatedRows() throws SQLException {
    long poster = member("bls-poster@farm.com");
    long worker = member("bls-worker@farm.com");
    List<Long> ids = new ArrayList<>();
    List<Long> jobs = insertPosts(poster);
    for (int i = 0; i < ROWS; i++) {
      long application = ApplicationFixture.insert(jdbc, jobs.get(i), worker, "ACCEPTED");
      LocalDate date = LocalDate.of(2031, 1, 1).plusDays(i);
      WorkScheduleFixture.pending(jdbc, application, worker, date);
      ids.add(WorkScheduleFixture.idOf(jdbc, application, date));
    }

    assertLocksOnlyTargets(
        "work_schedule", ids, targets -> applicationMapper.lockPendingSchedulesForUpdate(targets));
  }

  @Test
  @DisplayName("[BAT-01] cancelLocked는 대상만 바꾸고 잠긴 무관한 행을 기다리지 않는다")
  void cancelLockedIgnoresUnrelatedRows() throws SQLException {
    List<Long> ids = insertApplications();

    assertUpdateIgnoresUnrelatedRows(
        "job_application",
        ids,
        targets -> applicationMapper.cancelLocked(targets, CanceledBy.SYSTEM, NOW, null));
    assertThat(
            jdbc.queryForList(
                "SELECT status FROM job_application WHERE id IN (" + joinIds(targetsOf(ids)) + ")",
                String.class))
        .allMatch("CANCELED"::equals);
    assertThat(statusOf("job_application", ids.get(UNRELATED))).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[BAT-01] cancelBySystemLocked는 대상만 바꾸고 잠긴 무관한 행을 기다리지 않는다")
  void cancelBySystemLockedIgnoresUnrelatedRows() throws SQLException {
    long poster = member("bls-poster@farm.com");
    long worker = member("bls-worker@farm.com");
    List<Long> ids =
        insertPosts(poster).stream()
            .map(job -> JobOfferFixture.insert(jdbc, job, null, poster, worker, "OFFERED"))
            .toList();

    assertUpdateIgnoresUnrelatedRows(
        "job_offer", ids, targets -> jobOfferMapper.cancelBySystemLocked(targets, NOW));
    assertThat(
            jdbc.queryForList(
                "SELECT status FROM job_offer WHERE id IN (" + joinIds(targetsOf(ids)) + ")",
                String.class))
        .allMatch("CANCELED"::equals);
    assertThat(statusOf("job_offer", ids.get(UNRELATED))).isEqualTo("OFFERED");
  }

  @Test
  @DisplayName("[BAT-01] finishLocked는 대상만 바꾸고 잠긴 무관한 행을 기다리지 않는다")
  void finishLockedIgnoresUnrelatedRows() throws SQLException {
    long poster = member("bls-poster@farm.com");
    long worker = member("bls-worker@farm.com");
    List<Long> ids =
        insertPosts(poster).stream()
            .map(job -> ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED"))
            .toList();

    assertUpdateIgnoresUnrelatedRows(
        "job_application",
        ids,
        targets -> applicationMapper.finishLocked(targets, ApplicationStatus.COMPLETED, NOW));
    assertThat(
            jdbc.queryForList(
                "SELECT status FROM job_application WHERE id IN (" + joinIds(targetsOf(ids)) + ")",
                String.class))
        .allMatch("COMPLETED"::equals);
    assertThat(statusOf("job_application", ids.get(UNRELATED))).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName("[BAT-01] attendLocked는 대상만 바꾸고 잠긴 무관한 행을 기다리지 않는다")
  void attendLockedIgnoresUnrelatedRows() throws SQLException {
    long poster = member("bls-poster@farm.com");
    long worker = member("bls-worker@farm.com");
    List<Long> ids = new ArrayList<>();
    List<Long> jobs = insertPosts(poster);
    for (int i = 0; i < ROWS; i++) {
      long application = ApplicationFixture.insert(jdbc, jobs.get(i), worker, "ACCEPTED");
      LocalDate date = LocalDate.of(2031, 1, 1).plusDays(i);
      WorkScheduleFixture.pending(jdbc, application, worker, date);
      ids.add(WorkScheduleFixture.idOf(jdbc, application, date));
    }

    assertUpdateIgnoresUnrelatedRows(
        "work_schedule", ids, targets -> applicationMapper.attendLocked(targets, NOW));
    assertThat(
            jdbc.queryForList(
                "SELECT attendance FROM work_schedule WHERE id IN ("
                    + joinIds(targetsOf(ids))
                    + ")",
                String.class))
        .allMatch("ATTENDED"::equals);
    assertThat(
            jdbc.queryForObject(
                "SELECT attendance FROM work_schedule WHERE id = ?",
                String.class,
                ids.get(UNRELATED)))
        .isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[JOB-05] cancelAcceptedLocked는 대상만 바꾸고 잠긴 무관한 행을 기다리지 않는다")
  void cancelAcceptedLockedIgnoresUnrelatedRows() throws SQLException {
    long poster = member("bls-poster@farm.com");
    long worker = member("bls-worker@farm.com");
    List<Long> ids =
        insertPosts(poster).stream()
            .map(job -> ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED"))
            .toList();

    assertUpdateIgnoresUnrelatedRows(
        "job_application",
        ids,
        targets ->
            assertThat(
                    applicationMapper.cancelAcceptedLocked(targets, CanceledBy.POSTER, NOW, "사유"))
                .isEqualTo(ROWS - 1));
    assertThat(statusOf("job_application", ids.get(UNRELATED))).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName("[JOB-05] findPendingSchedulesForUpdate는 대상만 잠그고 잠긴 무관한 근무를 기다리지 않는다")
  void pendingScheduleLockIgnoresUnrelatedRows() throws SQLException {
    assertLocksOnlyTargets(
        "work_schedule",
        insertPendingSchedules(),
        targets ->
            applicationMapper.findPendingSchedulesForUpdate(targets).stream()
                .map(PendingSchedule::id)
                .toList());
  }

  @Test
  @DisplayName("[JOB-05] deletePendingByIds는 대상만 지우고 잠긴 무관한 근무를 기다리지 않으며 PENDING이 아닌 근무는 지우지 않는다")
  void deletePendingByIdsIgnoresUnrelatedRows() throws SQLException {
    List<Long> ids = insertPendingSchedules();
    jdbc.update("UPDATE work_schedule SET attendance = 'ATTENDED' WHERE id = ?", ids.get(0));

    assertUpdateIgnoresUnrelatedRows(
        "work_schedule",
        ids,
        targets -> assertThat(applicationMapper.deletePendingByIds(targets)).isEqualTo(ROWS - 2));
    assertThat(jdbc.queryForList("SELECT id FROM work_schedule ORDER BY id", Long.class))
        .containsExactly(ids.get(0), ids.get(UNRELATED));
  }

  @Test
  @DisplayName("[BAT-01] closeLocked는 대상만 바꾸고 잠긴 무관한 행을 기다리지 않는다")
  void closeLockedIgnoresUnrelatedRows() throws SQLException {
    List<Long> ids = insertPosts(member("bls-poster@farm.com"));

    assertUpdateIgnoresUnrelatedRows(
        "job_post", ids, targets -> jobMapper.closeLocked(targets, NOW));
    assertThat(
            jdbc.queryForList(
                "SELECT status FROM job_post WHERE id IN (" + joinIds(targetsOf(ids)) + ")",
                String.class))
        .allMatch("CLOSED"::equals);
    assertThat(statusOf("job_post", ids.get(UNRELATED))).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[BAT-01] completeLocked는 대상만 바꾸고 잠긴 무관한 행을 기다리지 않는다")
  void completeLockedIgnoresUnrelatedRows() throws SQLException {
    List<Long> ids = insertPosts(member("bls-poster@farm.com"), "CLOSED");

    assertUpdateIgnoresUnrelatedRows(
        "job_post", ids, targets -> jobMapper.completeLocked(targets, NOW));
    assertThat(
            jdbc.queryForList(
                "SELECT status FROM job_post WHERE id IN (" + joinIds(targetsOf(ids)) + ")",
                String.class))
        .allMatch("COMPLETED"::equals);
    assertThat(statusOf("job_post", ids.get(UNRELATED))).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName("[BAT-01] 알림 대부분을 id로 지울 때 대상이 아닌 알림이 잠겨 있어도 기다리지 않고 대상만 지운다")
  void notificationDeleteIgnoresUnrelatedRows() throws SQLException {
    for (int i = 0; i < ROWS; i++) {
      jdbc.update(
          "INSERT INTO notification (member_id, type, message, created_at)"
              + " VALUES (900000001, 'GRADE_UP', '보관 기간 지남', ?)",
          NOW);
    }
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM notification WHERE member_id = 900000001 ORDER BY id", Long.class);

    assertUpdateIgnoresUnrelatedRows(
        "notification",
        ids,
        targets -> assertThat(notificationMapper.deleteByIds(targets)).isEqualTo(ROWS - 1));
    assertThat(
            jdbc.queryForList(
                "SELECT id FROM notification WHERE member_id = 900000001", Long.class))
        .containsExactly(ids.get(UNRELATED));
  }

  @Test
  @DisplayName("[NOT-01] 알림 대부분을 id로 읽음 처리할 때 대상이 아닌 알림이 잠겨 있어도 기다리지 않고 대상만 바꾼다")
  void notificationMarkReadIgnoresUnrelatedRows() throws SQLException {
    for (int i = 0; i < ROWS; i++) {
      jdbc.update(
          "INSERT INTO notification (member_id, type, message, created_at)"
              + " VALUES (900000001, 'GRADE_UP', '안 읽음', ?)",
          NOW);
    }
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM notification WHERE member_id = 900000001 ORDER BY id", Long.class);

    assertUpdateIgnoresUnrelatedRows(
        "notification",
        ids,
        targets -> assertThat(notificationMapper.markReadByIds(targets, NOW)).isEqualTo(ROWS - 1));
    assertThat(
            jdbc.queryForList(
                "SELECT id FROM notification WHERE member_id = 900000001 AND read_at IS NULL",
                Long.class))
        .containsExactly(ids.get(UNRELATED));
  }

  @Test
  @DisplayName(
      "[BAT-01] 끝난 발송 기록 대부분을 id로 지울 때 대상이 아닌 기록이 잠겨 있어도 기다리지 않고, 넘긴 id 가운데 보관 기간 안의 PENDING은 지우지 않는다")
  void outboxDeleteIgnoresUnrelatedRowsAndKeepsPending() throws SQLException {
    for (int i = 0; i < ROWS; i++) {
      jdbc.update(
          "INSERT INTO notification_outbox (notification_id, member_id, type, status,"
              + " attempt_count, send_after, next_attempt_at, created_at)"
              + " VALUES (?, 900000001, 'GRADE_UP', ?, 1, ?, ?, ?)",
          800_000_000L + i,
          i == 0 ? "PENDING" : "SENT",
          NOW,
          NOW,
          NOW);
    }
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM notification_outbox WHERE member_id = 900000001 ORDER BY id",
            Long.class);

    assertUpdateIgnoresUnrelatedRows(
        "notification_outbox",
        ids,
        targets ->
            assertThat(notificationOutboxMapper.deleteExpiredByIds(targets, NOW.minusDays(60)))
                .isEqualTo(ROWS - 2));
    assertThat(
            jdbc.queryForList(
                "SELECT id FROM notification_outbox WHERE member_id = 900000001", Long.class))
        .containsExactlyInAnyOrder(ids.get(0), ids.get(UNRELATED));
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
  }

  private List<Long> insertPosts(long poster) {
    return insertPosts(poster, "OPEN");
  }

  private List<Long> insertPosts(long poster, String status) {
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < ROWS; i++) {
      ids.add(JobFixture.insert(jdbc, poster, status));
    }
    return ids;
  }

  private List<Long> insertPendingSchedules() {
    long poster = member("bls-poster@farm.com");
    long worker = member("bls-worker@farm.com");
    List<Long> ids = new ArrayList<>();
    List<Long> jobs = insertPosts(poster);
    for (int i = 0; i < ROWS; i++) {
      long application = ApplicationFixture.insert(jdbc, jobs.get(i), worker, "ACCEPTED");
      LocalDate date = LocalDate.of(2031, 1, 1).plusDays(i);
      WorkScheduleFixture.pending(jdbc, application, worker, date);
      ids.add(WorkScheduleFixture.idOf(jdbc, application, date));
    }
    return ids;
  }

  private List<Long> insertApplications() {
    long poster = member("bls-poster@farm.com");
    long worker = member("bls-worker@farm.com");
    return insertPosts(poster).stream()
        .map(job -> ApplicationFixture.insert(jdbc, job, worker, "APPLIED"))
        .toList();
  }

  private static List<Long> targetsOf(List<Long> ids) {
    long unrelated = ids.get(UNRELATED);
    return ids.stream().filter(id -> id != unrelated).toList();
  }

  private static String joinIds(List<Long> ids) {
    return String.join(",", ids.stream().map(String::valueOf).toList());
  }

  private String statusOf(String table, long id) {
    return jdbc.queryForObject("SELECT status FROM " + table + " WHERE id = ?", String.class, id);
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

  private void assertUpdateIgnoresUnrelatedRows(
      String table, List<Long> ids, Consumer<List<Long>> update) throws SQLException {
    assertThat(ids).hasSize(ROWS);
    long unrelated = ids.get(UNRELATED);
    List<Long> targets = ids.stream().filter(id -> id != unrelated).toList();

    try (Connection other = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword())) {
      other.setAutoCommit(false);
      try (var statement = other.createStatement()) {
        statement.executeQuery(
            "SELECT id FROM " + table + " WHERE id = " + unrelated + " FOR UPDATE");

        new TransactionTemplate(transactionManager)
            .executeWithoutResult(tx -> update.accept(targets));
      } finally {
        other.rollback();
      }
    }
  }
}
