package com.farmlink.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.service.SettlementService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SettlementCreateServiceTest extends IntegrationTestBase {

  private static final LocalDate D = LocalDate.of(2031, 4, 1);

  @Autowired SettlementService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName("[PAY-01] ATTENDED(SYSTEM) 1일과 ATTENDED(POSTER) 1일이면 work_days 2다 (checked_by 무관)")
  void checkedByIsIrrelevant() {
    long[] ids = completedApplication();
    WorkScheduleFixture.attended(jdbc, ids[2], ids[1], D.minusDays(1), "SYSTEM");
    WorkScheduleFixture.attended(jdbc, ids[2], ids[1], D, "POSTER");

    Optional<SettlementItem> created = service.createFor(ids[2]);

    assertThat(created).isPresent();
    assertThat(created.get().workDays()).isEqualTo(2);
    assertThat(created.get().amount()).isEqualTo(240000);
    assertThat(created.get().status().name()).isEqualTo("UNPAID");
  }

  @Test
  @DisplayName("[PAY-01] 정산이 이미 있는 지원에 createFor를 다시 호출하면 기존 정산을 돌려주고 행은 1개다")
  void idempotent() {
    long[] ids = completedApplication();
    WorkScheduleFixture.attended(jdbc, ids[2], ids[1], D, "POSTER");

    SettlementItem first = service.createFor(ids[2]).orElseThrow();
    SettlementItem second = service.createFor(ids[2]).orElseThrow();

    assertThat(second.id()).isEqualTo(first.id());
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE application_id = ?", Integer.class, ids[2]))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[PAY-01] 출근한 날이 0일이면 createFor는 empty이고 정산 행이 없다")
  void noAttendanceIsEmpty() {
    long[] ids = completedApplication();
    WorkScheduleFixture.noShow(jdbc, ids[2], ids[1], D);

    assertThat(service.createFor(ids[2])).isEmpty();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isZero();
  }

  @Test
  @DisplayName("[PAY-01] 정산 생성 뒤 공고 일당이 바뀌어도 정산의 daily_wage는 생성 시점 값이다")
  void dailyWageIsSnapshot() {
    long[] ids = completedApplication();
    WorkScheduleFixture.attended(jdbc, ids[2], ids[1], D, "POSTER");
    service.createFor(ids[2]);

    jdbc.update("UPDATE job_post SET daily_wage = 150000 WHERE id = ?", ids[3]);

    assertThat(service.createFor(ids[2]).orElseThrow().dailyWage()).isEqualTo(120000);
    assertThat(
            jdbc.queryForObject(
                "SELECT daily_wage FROM settlement WHERE application_id = ?",
                Integer.class,
                ids[2]))
        .isEqualTo(120000);
  }

  @Test
  @DisplayName("[PAY-01] 정산 생성 시 poster_id와 worker_id는 공고 구인자와 지원 작업자로 채워진다")
  void partiesAreFilled() {
    long[] ids = completedApplication();
    WorkScheduleFixture.attended(jdbc, ids[2], ids[1], D, "POSTER");

    SettlementItem item = service.createFor(ids[2]).orElseThrow();

    assertThat(item.poster().id()).isEqualTo(ids[0]);
    assertThat(item.worker().id()).isEqualTo(ids[1]);
    assertThat(
            jdbc.queryForObject(
                "SELECT poster_id FROM settlement WHERE id = ?", Long.class, item.id()))
        .isEqualTo(ids[0]);
    assertThat(
            jdbc.queryForObject(
                "SELECT worker_id FROM settlement WHERE id = ?", Long.class, item.id()))
        .isEqualTo(ids[1]);
  }

  @Test
  @DisplayName("[PAY-01] createForAll은 여러 지원의 정산을 한 번에 만들고 지원마다 출근 일수와 금액이 맞다")
  void createForAllInsertsMultiple() {
    long[] first = completedApplication("all1");
    long[] second = completedApplication("all2");
    long[] third = completedApplication("all3");
    WorkScheduleFixture.attended(jdbc, first[2], first[1], D.minusDays(1), "SYSTEM");
    WorkScheduleFixture.attended(jdbc, first[2], first[1], D, "POSTER");
    WorkScheduleFixture.attended(jdbc, second[2], second[1], D, "POSTER");
    WorkScheduleFixture.attended(jdbc, third[2], third[1], D.minusDays(1), "SYSTEM");
    WorkScheduleFixture.attended(jdbc, third[2], third[1], D, "POSTER");

    service.createForAll(List.of(second[2], first[2], third[2]));

    assertThat(
            jdbc.queryForList(
                "SELECT application_id, work_days, amount, status FROM settlement ORDER BY application_id"))
        .extracting(row ->
            Map.of(
                "application_id", row.get("application_id"),
                "work_days", row.get("work_days"),
                "amount", row.get("amount"),
                "status", row.get("status")))
        .containsExactlyInAnyOrder(
            Map.of(
                "application_id", first[2], "work_days", 2, "amount", 240000, "status", "UNPAID"),
            Map.of(
                "application_id", second[2], "work_days", 1, "amount", 120000, "status", "UNPAID"),
            Map.of(
                "application_id", third[2], "work_days", 2, "amount", 240000, "status", "UNPAID"));
  }

  @Test
  @DisplayName("[PAY-01] createForAll도 시급 공고는 시급과 하루 근무 시간을 남기고 일당 공고는 둘 다 NULL이다")
  void createForAllKeepsHourlyWage() {
    long[] hourly = completedApplication("allhourly");
    long[] daily = completedApplication("alldaily");
    JobFixture.setHourlyPay(jdbc, hourly[3], 11500, "13:30", 30, 57500);
    WorkScheduleFixture.attended(jdbc, hourly[2], hourly[1], D, "POSTER");
    WorkScheduleFixture.attended(jdbc, daily[2], daily[1], D, "POSTER");

    service.createForAll(List.of(hourly[2], daily[2]));

    assertThat(
            jdbc.queryForMap(
                "SELECT hourly_wage, work_minutes, amount FROM settlement"
                    + " WHERE application_id = ?",
                hourly[2]))
        .containsEntry("hourly_wage", 11500)
        .containsEntry("work_minutes", 300)
        .containsEntry("amount", 57500);
    assertThat(
            jdbc.queryForMap(
                "SELECT hourly_wage, work_minutes, amount FROM settlement"
                    + " WHERE application_id = ?",
                daily[2]))
        .containsEntry("hourly_wage", null)
        .containsEntry("work_minutes", null)
        .containsEntry("amount", 120000);
  }

  @Test
  @DisplayName("[PAY-01] createForAll은 출근 0일 지원과 이미 정산이 있는 지원을 빼고 새 지원만 만든다")
  void createForAllSkipsZeroAttendanceAndExisting() {
    long[] valid = completedApplication("allvalid");
    long[] noAttendance = completedApplication("allzero");
    long[] existing = completedApplication("allexisting");
    WorkScheduleFixture.attended(jdbc, valid[2], valid[1], D, "POSTER");
    WorkScheduleFixture.noShow(jdbc, noAttendance[2], noAttendance[1], D);
    WorkScheduleFixture.attended(jdbc, existing[2], existing[1], D, "POSTER");
    jdbc.update(
        "INSERT INTO settlement (application_id, poster_id, worker_id, daily_wage, work_days,"
            + " amount, status, created_at) VALUES (?, ?, ?, 120000, 1, 777, 'PAID', ?)",
        existing[2],
        existing[0],
        existing[1],
        D.atStartOfDay());

    service.createForAll(List.of(valid[2], noAttendance[2], existing[2]));

    assertThat(
            jdbc.queryForList(
                "SELECT application_id, work_days, amount, status FROM settlement"
                    + " ORDER BY application_id"))
        .extracting(row ->
            Map.of(
                "application_id", row.get("application_id"),
                "work_days", row.get("work_days"),
                "amount", row.get("amount"),
                "status", row.get("status")))
        .containsExactlyInAnyOrder(
            Map.of(
                "application_id", valid[2], "work_days", 1, "amount", 120000, "status", "UNPAID"),
            Map.of("application_id", existing[2], "work_days", 1, "amount", 777, "status", "PAID"));
  }

  private long[] completedApplication() {
    return completedApplication("sp");
  }

  private long[] completedApplication(String key) {
    long posterId =
        MemberFixture.insert(jdbc, encoder, "sp-" + key + "@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, encoder, "sw-" + key + "@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(D.minusDays(1), D));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    return new long[] {posterId, workerId, applicationId, jobId};
  }
}
