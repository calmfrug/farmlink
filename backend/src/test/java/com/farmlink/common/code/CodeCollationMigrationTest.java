package com.farmlink.common.code;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class CodeCollationMigrationTest extends IntegrationTestBase {

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  @Test
  @DisplayName("V3 마이그레이션이 성공으로 기록된다")
  void migrationV3Succeeded() {
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '3' AND success = 1",
                Integer.class))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("공통코드 조회는 대소문자가 다른 그룹 코드를 같은 값으로 보지 않는다")
  void commonCodeComparisonIsCaseSensitive() {
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM common_code WHERE group_code = 'region'", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("member.grade_code에 대소문자만 다른 등급 코드를 넣으면 FK 위반이다")
  void gradeCodeForeignKeyIsCaseSensitive() {
    long id = MemberFixture.insert(jdbc, passwordEncoder, "kim@farm.com", "USER", "ACTIVE");

    assertThatThrownBy(
            () -> jdbc.update("UPDATE member SET grade_code = 'sprout' WHERE id = ?", id))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("ERD 머리말의 코드 값 컬럼은 모두 정렬 규칙이 utf8mb4_0900_as_cs다")
  void codeColumnsAreCaseSensitive() {
    List<String> columns =
        jdbc.queryForList(
            "SELECT CONCAT(table_name, '.', column_name) FROM information_schema.columns"
                + " WHERE table_schema = DATABASE()"
                + " AND CONCAT(table_name, '.', column_name) IN ("
                + String.join(", ", CODE_COLUMNS.stream().map(c -> "'" + c + "'").toList())
                + ") AND collation_name = 'utf8mb4_0900_as_cs'",
            String.class);

    assertThat(columns).containsExactlyInAnyOrderElementsOf(CODE_COLUMNS);
  }

  private static final List<String> CODE_COLUMNS =
      List.of(
          "common_code_group.group_code",
          "common_code.group_code",
          "common_code.code",
          "grade_policy.grade_code",
          "member.region_code",
          "member.grade_code",
          "grade_history.before_grade",
          "grade_history.after_grade");
}
