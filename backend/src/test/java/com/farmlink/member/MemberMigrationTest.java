package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class MemberMigrationTest extends IntegrationTestBase {

  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("[GRD-01] grade_policy는 sort_order 순으로 4단계이고 값이 초기 데이터와 같다")
  void gradePolicySeed() {
    List<String> rows =
        jdbc.queryForList(
            "SELECT CONCAT_WS(':', grade_code, grade_name, sort_order, min_completed,"
                + " IFNULL(min_rating, 'NULL'), IFNULL(max_penalty, 'NULL'))"
                + " FROM grade_policy ORDER BY sort_order",
            String.class);

    assertThat(rows)
        .containsExactly(
            "SPROUT:새싹:1:0:NULL:NULL",
            "NORMAL:일반:2:3:3.0:2",
            "GOOD:우수:3:10:4.0:1",
            "BEST:최우수:4:30:4.5:0");
  }

  @Test
  @DisplayName("V2 마이그레이션이 성공으로 기록된다")
  void migrationV2Succeeded() {
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '2' AND success = 1",
                Integer.class))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("member에 UNIQUE(email)과 (member_type, status) 인덱스가 있다")
  void memberIndexes() {
    List<String> indexes =
        jdbc.queryForList(
            "SELECT CONCAT(IF(MAX(non_unique) = 0, 'UNIQUE', 'INDEX'), ':',"
                + " GROUP_CONCAT(column_name ORDER BY seq_in_index))"
                + " FROM information_schema.statistics"
                + " WHERE table_schema = DATABASE() AND table_name = 'member'"
                + " GROUP BY index_name",
            String.class);

    assertThat(indexes).contains("UNIQUE:email", "INDEX:member_type,status");
  }
}
