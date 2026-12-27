package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.report.dto.PastReport;
import com.farmlink.report.dto.ReportItem;
import com.farmlink.report.dto.ReportSearchRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Map;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReportReasonNameTest extends IntegrationTestBase {

  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final PageRequest PAGE = new PageRequest(0, 20);
  private static final ReportSearchRequest ALL = new ReportSearchRequest(null, null, null, null);

  @Autowired ReportService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private long reporterId;
  private long targetId;
  private long adminId;

  @BeforeEach
  void setUp() {
    reporterId = MemberFixture.insertCounterpart(jdbc, "reason-reporter@farm.com");
    targetId = MemberFixture.insertCounterpart(jdbc, "reason-target@farm.com");
    adminId = MemberFixture.insertCounterpart(jdbc, "reason-admin@farm.com");
  }

  @Test
  @DisplayName("[RPT-03] 내 신고가 1건에서 3건으로 늘어도 내 신고 목록의 조회 횟수는 같다")
  void mineSelectsDoNotGrow() {
    reportOthers(0, 1);
    long one = selects(() -> assertThat(service.listMine(reporterId, PAGE).content()).hasSize(1));
    reportOthers(1, 3);

    long three = selects(() -> assertThat(service.listMine(reporterId, PAGE).content()).hasSize(3));

    assertThat(three).isEqualTo(one);
  }

  @Test
  @DisplayName("[RPT-04] 신고가 1건에서 3건으로 늘어도 관리자 신고 목록의 조회 횟수는 같다")
  void searchSelectsDoNotGrow() {
    reportOthers(0, 1);
    long one = selects(() -> assertThat(service.search(ALL, PAGE).content()).hasSize(1));
    reportOthers(1, 3);

    long three = selects(() -> assertThat(service.search(ALL, PAGE).content()).hasSize(3));

    assertThat(three).isEqualTo(one);
  }

  @Test
  @DisplayName("[RPT-04] 지난 신고가 1건에서 3건으로 늘어도 신고 상세의 조회 횟수는 같다")
  void detailSelectsDoNotGrow() {
    long id = ReportFixture.insert(jdbc, targetId, reporterId, CREATED_AT);
    pastReport(1);
    long one = selects(() -> assertThat(service.get(id).pastReports()).hasSize(1));
    pastReport(2);
    pastReport(3);

    long three = selects(() -> assertThat(service.get(id).pastReports()).hasSize(3));

    assertThat(three).isEqualTo(one);
  }

  @Test
  @DisplayName("[RPT-04] 사용 안 함으로 바뀐 사유도 내 신고, 관리자 신고 목록, 지난 신고에 이름이 나온다")
  void inactiveReasonKeepsName() {
    pastReport(1);
    long id = ReportFixture.insert(jdbc, reporterId, targetId, CREATED_AT);
    int changed =
        jdbc.update(
            "UPDATE common_code SET use_yn = 'N'"
                + " WHERE group_code = 'REPORT_REASON' AND code = 'NO_SHOW'");

    assertThat(changed).isOne();
    assertThat(service.listMine(reporterId, PAGE).content())
        .extracting(ReportItem::reasonName)
        .containsExactly("노쇼", "노쇼");
    assertThat(service.search(ALL, PAGE).content())
        .extracting(ReportItem::reasonName)
        .containsExactly("노쇼", "노쇼");
    assertThat(service.get(id).pastReports())
        .extracting(PastReport::reasonName)
        .containsExactly("노쇼");
  }

  @Test
  @DisplayName("[RPT-03] 내 신고 목록은 다른 회원의 신고를 읽지 않는다")
  void mineReadsOnlyOwnReports() throws SQLException {
    reportOthers(0, 300);
    ReportFixture.insert(jdbc, targetId, reporterId, CREATED_AT);
    MapperQuery query =
        MapperQuery.of(
            sqlSessionFactory,
            "com.farmlink.report.mapper.ReportMapper.findRowsByReporter",
            Map.of("reporterId", targetId, "limit", 20, "offset", 0L));
    Connection connection = DataSourceUtils.getConnection(jdbc.getDataSource());

    assertThat(query.rows(connection)).hasSize(1);
    assertThat(query.rowsRead(connection)).isLessThanOrEqualTo(12);
  }

  private void reportOthers(int from, int to) {
    for (int i = from; i < to; i++) {
      long otherId = MemberFixture.insertCounterpart(jdbc, "reason-" + i + "@farm.com");
      ReportFixture.insert(jdbc, reporterId, otherId, CREATED_AT.plusMinutes(i));
    }
  }

  private void pastReport(int day) {
    LocalDateTime createdAt = CREATED_AT.minusDays(day);
    ReportFixture.insertProcessed(
        jdbc, reporterId, targetId, "DISMISSED", adminId, createdAt, createdAt.plusHours(1));
  }

  private long selects(Runnable read) {
    long before = selectCount();
    read.run();
    return selectCount() - before;
  }

  private long selectCount() {
    return jdbc.queryForObject(
        "SHOW SESSION STATUS LIKE 'Com_select'", (row, number) -> row.getLong("Value"));
  }
}
