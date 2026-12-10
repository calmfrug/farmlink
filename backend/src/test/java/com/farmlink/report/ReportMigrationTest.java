package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ReportMigrationTest extends IntegrationTestBase {

  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("report·member_block의 FK 컬럼마다 ERD 이름의 인덱스가 있다")
  void foreignKeyColumnsHaveNamedIndexes() {
    List<String> indexes =
        jdbc.queryForList(
            "SELECT CONCAT(table_name, ':', index_name, ':',"
                + " GROUP_CONCAT(column_name ORDER BY seq_in_index))"
                + " FROM information_schema.statistics"
                + " WHERE table_schema = DATABASE()"
                + " AND table_name IN ('report', 'member_block')"
                + " GROUP BY table_name, index_name",
            String.class);

    assertThat(indexes)
        .contains(
            "report:idx_report_admin:admin_id",
            "report:idx_report_block:block_id",
            "member_block:idx_member_block_report:report_id",
            "member_block:idx_member_block_blocked_by:blocked_by",
            "member_block:idx_member_block_released_by:released_by");
  }
}
