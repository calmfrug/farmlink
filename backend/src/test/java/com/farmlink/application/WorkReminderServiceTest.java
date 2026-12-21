package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class WorkReminderServiceTest extends SpyBeansIntegrationTestBase {

  private static final Clock DAY1 =
      Clock.fixed(Instant.parse("2031-03-31T15:10:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock DAY2 =
      Clock.fixed(Instant.parse("2031-04-01T15:10:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 2);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName(
      "[NOT-06] 내일 작업일을 고른 ACCEPTED 지원이 있으면 remindWork는 작업자에게 WORK_REMINDER를 한 건 만들고 문구에 공고 제목과 M/d 작업일이 있으며 applicationId가 채워지고 outbox가 PENDING(send_after 실행일 09:00)이며 1을 돌려준다")
  void createsReminderForTomorrowWorkDate() {
    doReturn(DAY1.instant()).when(clock).instant();
    long poster = member("wrs-poster@farm.com");
    long worker = member("wrs-worker@farm.com");
    long job = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(WORK_DATE));
    long application = ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");

    int created = applicationService.remindWork(TARGET);

    assertThat(created).isEqualTo(1);
    List<Map<String, Object>> notifications =
        jdbc.queryForList(
            "SELECT member_id, type, message, job_post_id, application_id, dedupe_key"
                + " FROM notification");
    assertThat(notifications)
        .singleElement()
        .satisfies(n ->
            assertThat(n)
                .containsEntry("member_id", worker)
                .containsEntry("type", "WORK_REMINDER")
                .containsEntry("message", "내일(4/2) \"사과 수확 일손\" 일이 있어요. 시간과 장소를 확인하세요.")
                .containsEntry("job_post_id", job)
                .containsEntry("application_id", application)
                .containsEntry("dedupe_key", "WORK_REMINDER:" + application + ":2031-04-02"));
    assertThat(
            jdbc.queryForMap("SELECT status, attempt_count, send_after FROM notification_outbox"))
        .containsEntry("status", "PENDING")
        .containsEntry("attempt_count", 0)
        .containsEntry("send_after", LocalDateTime.of(2031, 4, 1, 9, 0));
  }

  @Test
  @DisplayName("[NOT-06] 같은 targetDate로 두 번 실행하면 두 번째 실행은 알림과 outbox를 늘리지 않고 0을 돌려준다")
  void rerunWithSameTargetDateDoesNotDuplicate() {
    doReturn(DAY1.instant()).when(clock).instant();
    long poster = member("wrs-poster@farm.com");
    long worker = member("wrs-worker@farm.com");
    long job = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    assertThat(applicationService.remindWork(TARGET)).isEqualTo(1);

    assertThat(applicationService.remindWork(TARGET)).isZero();

    assertThat(count("notification")).isEqualTo(1);
    assertThat(count("notification_outbox")).isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-06] 첫 실행 뒤 새로 수락된 지원이 있으면 다시 실행할 때 그 작업자의 알림과 outbox만 한 건씩 늘고 1을 돌려준다")
  void rerunRemindsOnlyNewlyAccepted() {
    doReturn(DAY1.instant()).when(clock).instant();
    long poster = member("wrs-poster@farm.com");
    long worker1 = member("wrs-worker1@farm.com");
    long worker2 = member("wrs-worker2@farm.com");
    long job = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, job, worker1, "ACCEPTED");
    assertThat(applicationService.remindWork(TARGET)).isEqualTo(1);
    Map<String, Object> existingOutbox =
        jdbc.queryForMap(
            "SELECT o.id, o.notification_id, o.send_after FROM notification_outbox o"
                + " JOIN notification n ON n.id = o.notification_id"
                + " WHERE n.member_id = ?",
            worker1);
    ApplicationFixture.insert(jdbc, job, worker2, "ACCEPTED");

    assertThat(applicationService.remindWork(TARGET)).isEqualTo(1);

    assertThat(jdbc.queryForList("SELECT member_id FROM notification ORDER BY id", Long.class))
        .containsExactly(worker1, worker2);
    assertThat(
            jdbc.queryForList("SELECT member_id FROM notification_outbox ORDER BY id", Long.class))
        .containsExactly(worker1, worker2);
    assertThat(
            jdbc.queryForMap(
                "SELECT o.id, o.notification_id, o.send_after FROM notification_outbox o"
                    + " JOIN notification n ON n.id = o.notification_id"
                    + " WHERE n.member_id = ?",
                worker1))
        .isEqualTo(existingOutbox);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox o"
                    + " JOIN notification n ON n.id = o.notification_id"
                    + " WHERE n.member_id = ?",
                Integer.class,
                worker1))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox o"
                    + " JOIN notification n ON n.id = o.notification_id"
                    + " WHERE n.member_id = ?",
                Integer.class,
                worker2))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[NOT-06] 내일과 모레를 작업일로 고른 ACCEPTED 지원에 오늘 기준 날짜로 하루 간격 두 번 실행하면 작업일마다 한 건씩 알림이 두 건이다")
  void remindsEachWorkDateOnConsecutiveDays() {
    doReturn(DAY1.instant()).when(clock).instant();
    long poster = member("wrs-poster@farm.com");
    long worker = member("wrs-worker@farm.com");
    long job =
        JobFixture.insert(
            jdbc, poster, "OPEN", CREATED_AT, List.of(WORK_DATE, WORK_DATE.plusDays(1)));
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");

    assertThat(applicationService.remindWork(TARGET)).isEqualTo(1);
    doReturn(DAY2.instant()).when(clock).instant();
    assertThat(applicationService.remindWork(TODAY)).isEqualTo(1);

    assertThat(jdbc.queryForList("SELECT message FROM notification ORDER BY id", String.class))
        .containsExactly(
            "내일(4/2) \"사과 수확 일손\" 일이 있어요. 시간과 장소를 확인하세요.",
            "내일(4/3) \"사과 수확 일손\" 일이 있어요. 시간과 장소를 확인하세요.");
    assertThat(count("notification_outbox")).isEqualTo(2);
  }

  @Test
  @DisplayName("[NOT-06] 같은 작업일의 ACCEPTED 지원이 OPEN 공고와 CLOSED 공고에 한 건씩 있으면 각 작업자에게 한 건씩 알림이 둘이다")
  void remindsEachAcceptedApplication() {
    doReturn(DAY1.instant()).when(clock).instant();
    long poster = member("wrs-poster@farm.com");
    long worker1 = member("wrs-worker1@farm.com");
    long worker2 = member("wrs-worker2@farm.com");
    long job = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(WORK_DATE));
    long closedJob = JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, job, worker1, "ACCEPTED");
    ApplicationFixture.insert(jdbc, closedJob, worker2, "ACCEPTED");

    int created = applicationService.remindWork(TARGET);

    assertThat(created).isEqualTo(2);
    assertThat(
            jdbc.queryForList(
                "SELECT member_id FROM notification WHERE type = 'WORK_REMINDER' ORDER BY member_id",
                Long.class))
        .containsExactly(worker1, worker2);
  }

  @Test
  @DisplayName(
      "[NOT-06] APPLIED·REJECTED·CANCELED 지원, CANCELED·HIDDEN·COMPLETED 공고의 ACCEPTED 지원, 내일이 아닌 날짜만 고른 지원은 알림을 만들지 않는다")
  void skipsExcludedApplicationsAndJobs() {
    doReturn(DAY1.instant()).when(clock).instant();
    long poster = member("wrs-poster@farm.com");
    long openJob = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, openJob, member("wrs-applied@farm.com"), "APPLIED");
    ApplicationFixture.insert(jdbc, openJob, member("wrs-rejected@farm.com"), "REJECTED");
    ApplicationFixture.insert(jdbc, openJob, member("wrs-canceled@farm.com"), "CANCELED");
    for (String status : List.of("CANCELED", "HIDDEN", "COMPLETED")) {
      long job = JobFixture.insert(jdbc, poster, status, CREATED_AT, List.of(WORK_DATE));
      ApplicationFixture.insert(
          jdbc, job, member("wrs-job-" + status.toLowerCase() + "@farm.com"), "ACCEPTED");
    }
    long otherDateJob =
        JobFixture.insert(
            jdbc,
            poster,
            "OPEN",
            CREATED_AT,
            List.of(WORK_DATE.plusDays(1), WORK_DATE.minusDays(1)));
    ApplicationFixture.insert(jdbc, otherDateJob, member("wrs-otherdate@farm.com"), "ACCEPTED");

    int created = applicationService.remindWork(TARGET);

    assertThat(created).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WORK_REMINDER'", Integer.class))
        .isZero();
    assertThat(count("notification_outbox")).isZero();
  }

  @Test
  @DisplayName("[NOT-06] 작업일이 실행일 이하가 되는 과거 targetDate(그제)와 그 작업일의 ACCEPTED 지원이면 알림이 없고 0을 돌려준다")
  void pastTargetDateCreatesNothing() {
    doReturn(DAY1.instant()).when(clock).instant();
    long poster = member("wrs-poster@farm.com");
    long worker = member("wrs-worker@farm.com");
    long job = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(TODAY));
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");

    int created = applicationService.remindWork(TODAY.minusDays(2));

    assertThat(created).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WORK_REMINDER'", Integer.class))
        .isZero();
    assertThat(count("notification_outbox")).isZero();
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, "USER", "ACTIVE");
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }
}
