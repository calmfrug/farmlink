package com.farmlink.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.admin.dto.StatsRequest;
import com.farmlink.admin.dto.StatsRow;
import com.farmlink.admin.service.AdminStatsService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.StatsFixture;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AdminStatsServiceTest extends IntegrationTestBase {

  @Autowired AdminStatsService service;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("[ADM-02] (E-09) 기간 합계 accepted 1, headcount 2000이면 matchRate는 0.05를 HALF_UP한 0.1이다")
  void matchRateRoundsHalfUp() {
    jdbc.update("DELETE FROM daily_stat");
    StatsFixture.dailyStat(jdbc, LocalDate.of(2026, 11, 3), "47", 1, 2000, 1, 0, 0L);

    List<StatsRow> rows =
        service.getStats(
            new StatsRequest(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null));

    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).matchRate()).isEqualTo(0.1);
  }
}
