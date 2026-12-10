package com.farmlink.common.schema;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ForeignKeyIndexTest extends IntegrationTestBase {

  @Autowired JdbcTemplate jdbc;

  record ForeignKey(String table, String name, List<String> columns) {}

  record Index(String table, String name, List<String> columns) {}

  @Test
  @DisplayName("Flyway 적용 뒤 모든 FK는 fk_ 이름이고 같은 순서의 선두 컬럼을 가진 명시 인덱스로 덮인다")
  void everyForeignKeyIsCoveredByAnExplicitIndex() {
    List<ForeignKey> foreignKeys = foreignKeys();
    List<String> violations = violations(foreignKeys, indexes());

    assertThat(foreignKeys).isNotEmpty();
    assertThat(violations).as(() -> String.join("\n", violations)).isEmpty();
  }

  @Test
  @DisplayName("이름 없는 FK는 MySQL이 컬럼 이름으로 만든 자동 인덱스가 있어도 위반이다")
  void unnamedForeignKeyIsViolation() {
    List<ForeignKey> foreignKeys = List.of(new ForeignKey("t", "t_ibfk_1", List.of("member_id")));
    List<Index> indexes =
        List.of(
            new Index("t", "PRIMARY", List.of("id")),
            new Index("t", "member_id", List.of("member_id")));

    assertThat(violations(foreignKeys, indexes)).isNotEmpty();
  }

  @Test
  @DisplayName("FOREIGN KEY some_name처럼 인덱스 이름만 준 FK는 위반이다")
  void foreignKeyWithOnlyIndexNameIsViolation() {
    List<ForeignKey> foreignKeys = List.of(new ForeignKey("t", "t_ibfk_1", List.of("member_id")));
    List<Index> indexes = List.of(new Index("t", "some_name", List.of("member_id")));

    assertThat(violations(foreignKeys, indexes)).isNotEmpty();
  }

  @Test
  @DisplayName("FK 이름과 대소문자만 다른 인덱스는 idx_·uk_ 이름이 아니므로 명시 인덱스가 아니다")
  void indexNamedLikeForeignKeyIsNotExplicit() {
    List<ForeignKey> foreignKeys =
        List.of(new ForeignKey("t", "fk_t_member", List.of("member_id")));
    List<Index> indexes = List.of(new Index("t", "FK_T_MEMBER", List.of("member_id")));

    assertThat(violations(foreignKeys, indexes)).isNotEmpty();
  }

  @Test
  @DisplayName("복합 FK (a,b)는 같은 순서의 명시 인덱스 (a,b) 하나로 덮인다")
  void compositeForeignKeyCoveredBySameOrderIndex() {
    List<ForeignKey> foreignKeys = List.of(new ForeignKey("t", "fk_t_parent", List.of("a", "b")));
    List<Index> indexes = List.of(new Index("t", "idx_t_a_b", List.of("a", "b")));

    assertThat(violations(foreignKeys, indexes)).isEmpty();
  }

  @Test
  @DisplayName("복합 FK (a,b)를 단일 인덱스 (a)와 (b)로 나눠 두면 위반이다")
  void compositeForeignKeyWithSplitIndexesIsViolation() {
    List<ForeignKey> foreignKeys = List.of(new ForeignKey("t", "fk_t_parent", List.of("a", "b")));
    List<Index> indexes =
        List.of(
            new Index("t", "idx_t_a", List.of("a")),
            new Index("t", "idx_t_b", List.of("b")),
            new Index("t", "fk_t_parent", List.of("a", "b")));

    assertThat(violations(foreignKeys, indexes)).isNotEmpty();
  }

  @Test
  @DisplayName("fk_ 이름이 아닌 FK는 명시 인덱스로 덮여 있어도 이름 위반 한 건이다")
  void unnamedForeignKeyWithExplicitIndexHasOnlyNameViolation() {
    List<ForeignKey> foreignKeys = List.of(new ForeignKey("t", "t_ibfk_1", List.of("member_id")));
    List<Index> indexes = List.of(new Index("t", "idx_t_member", List.of("member_id")));

    assertThat(violations(foreignKeys, indexes))
        .containsExactly(
            "t의 FK t_ibfk_1(member_id): 이름이 fk_로 시작하지 않는다. CONSTRAINT fk_t_<의미>로 이름을 붙인다(.claude/rules/migration.md)");
  }

  @Test
  @DisplayName("복합 FK (a,b)는 컬럼 순서가 다른 인덱스 (b,a)로 덮이지 않는다")
  void compositeForeignKeyWithReversedIndexIsViolation() {
    List<ForeignKey> foreignKeys = List.of(new ForeignKey("t", "fk_t_x", List.of("a", "b")));
    List<Index> indexes = List.of(new Index("t", "idx_t_b_a", List.of("b", "a")));

    assertThat(violations(foreignKeys, indexes)).containsExactly(compositeIndexViolation());
  }

  @Test
  @DisplayName("복합 FK (a,b)는 첫 컬럼만 같은 인덱스 (a,c)로 덮이지 않는다")
  void compositeForeignKeyWithSameFirstColumnIndexIsViolation() {
    List<ForeignKey> foreignKeys = List.of(new ForeignKey("t", "fk_t_x", List.of("a", "b")));
    List<Index> indexes = List.of(new Index("t", "idx_t_a_c", List.of("a", "c")));

    assertThat(violations(foreignKeys, indexes)).containsExactly(compositeIndexViolation());
  }

  private static String compositeIndexViolation() {
    return "t의 FK fk_t_x(a, b): 같은 순서의 선두 컬럼으로 덮는 명시 인덱스(PRIMARY, idx_, uk_)가 없다. 새 마이그레이션에 idx_t_a_b 인덱스를 더한다(docs/ERD.md 인덱스 표, .claude/rules/migration.md)";
  }

  static List<String> violations(List<ForeignKey> foreignKeys, List<Index> indexes) {
    List<String> violations = new ArrayList<>();
    for (ForeignKey foreignKey : foreignKeys) {
      String where =
          foreignKey.table()
              + "의 FK "
              + foreignKey.name()
              + "("
              + String.join(", ", foreignKey.columns())
              + ")";
      if (!foreignKey.name().startsWith("fk_")) {
        violations.add(
            where
                + ": 이름이 fk_로 시작하지 않는다. CONSTRAINT fk_"
                + foreignKey.table()
                + "_<의미>로 이름을 붙인다(.claude/rules/migration.md)");
      }
      boolean covered =
          indexes.stream()
              .anyMatch(index ->
                  index.table().equals(foreignKey.table())
                      && isExplicit(index.name())
                      && startsWith(index.columns(), foreignKey.columns()));
      if (!covered) {
        violations.add(
            where
                + ": 같은 순서의 선두 컬럼으로 덮는 명시 인덱스(PRIMARY, idx_, uk_)가 없다. 새 마이그레이션에 idx_"
                + foreignKey.table()
                + "_"
                + String.join("_", foreignKey.columns())
                + " 인덱스를 더한다(docs/ERD.md 인덱스 표, .claude/rules/migration.md)");
      }
    }
    return violations;
  }

  private static boolean isExplicit(String indexName) {
    return indexName.equals("PRIMARY")
        || indexName.startsWith("idx_")
        || indexName.startsWith("uk_");
  }

  private static boolean startsWith(List<String> indexColumns, List<String> foreignKeyColumns) {
    return indexColumns.size() >= foreignKeyColumns.size()
        && indexColumns.subList(0, foreignKeyColumns.size()).equals(foreignKeyColumns);
  }

  private List<ForeignKey> foreignKeys() {
    Map<List<String>, ForeignKey> byConstraint = new LinkedHashMap<>();
    jdbc.query(
        "SELECT table_name AS t, constraint_name AS c, column_name AS col"
            + " FROM information_schema.key_column_usage"
            + " WHERE table_schema = DATABASE() AND referenced_table_name IS NOT NULL"
            + " ORDER BY table_name, constraint_name, ordinal_position",
        rs -> {
          String table = rs.getString("t");
          String name = rs.getString("c");
          byConstraint
              .computeIfAbsent(
                  List.of(table, name), key -> new ForeignKey(table, name, new ArrayList<>()))
              .columns()
              .add(rs.getString("col"));
        });
    return List.copyOf(byConstraint.values());
  }

  private List<Index> indexes() {
    Map<List<String>, Index> byName = new LinkedHashMap<>();
    jdbc.query(
        "SELECT table_name AS t, index_name AS i, column_name AS col"
            + " FROM information_schema.statistics"
            + " WHERE table_schema = DATABASE()"
            + " ORDER BY table_name, index_name, seq_in_index",
        rs -> {
          String table = rs.getString("t");
          String name = rs.getString("i");
          byName
              .computeIfAbsent(
                  List.of(table, name), key -> new Index(table, name, new ArrayList<>()))
              .columns()
              .add(rs.getString("col"));
        });
    return List.copyOf(byName.values());
  }
}
