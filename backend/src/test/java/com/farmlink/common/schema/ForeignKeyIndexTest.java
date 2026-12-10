package com.farmlink.common.schema;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ForeignKeyIndexTest extends IntegrationTestBase {

  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("Flyway 적용 뒤 모든 FK 컬럼은 FK 자동 인덱스가 아닌 명시 인덱스의 선두 컬럼이다")
  void everyForeignKeyColumnLeadsAnExplicitIndex() {
    Integer foreignKeyColumns =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.key_column_usage"
                + " WHERE table_schema = DATABASE() AND referenced_table_name IS NOT NULL",
            Integer.class);

    List<String> missing =
        jdbc.queryForList(
            "SELECT DISTINCT CONCAT(k.table_name, '.', k.column_name)"
                + " FROM information_schema.key_column_usage k"
                + " WHERE k.table_schema = DATABASE()"
                + " AND k.referenced_table_name IS NOT NULL"
                + " AND NOT EXISTS ("
                + " SELECT 1 FROM information_schema.statistics s"
                + " WHERE s.table_schema = k.table_schema"
                + " AND s.table_name = k.table_name"
                + " AND s.column_name = k.column_name"
                + " AND s.seq_in_index = 1"
                + " AND s.index_name <> k.constraint_name)"
                + " ORDER BY 1",
            String.class);

    assertThat(foreignKeyColumns).isPositive();
    assertThat(missing)
        .as(() ->
            missing.stream()
                .map(column ->
                    column
                        + "에 명시 인덱스가 없다. 새 마이그레이션에 idx_"
                        + column.substring(0, column.indexOf('.'))
                        + "_<의미> 인덱스를 더한다(docs/ERD.md 인덱스 표, .claude/rules/migration.md)")
                .reduce((a, b) -> a + "\n" + b)
                .orElse(""))
        .isEmpty();
  }
}
