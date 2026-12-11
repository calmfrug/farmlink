package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.service.GradeService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class GradeAssignServiceTest extends IntegrationTestBase {

  private static final String REASON = "우수 활동 회원으로 지정합니다.";

  @Autowired GradeService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired Clock clock;

  private final JsonMapper json = JsonMapper.builder().build();
  private long adminId;
  private long userId;
  private LocalDate tomorrow;

  @BeforeEach
  void setUp() {
    adminId = MemberFixture.insert(jdbc, encoder, "gas-admin@farm.com", "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, encoder, "gas-user@farm.com", "USER", "ACTIVE");
    tomorrow = LocalDate.now(clock).plusDays(1);
  }

  @Test
  @DisplayName(
      "[GRD-03] GOOD인 회원을 GOOD으로 다시 지정하면 grade_locked_until이 새 값으로 바뀌고 MANUAL 이력이 before = after = GOOD으로 생긴다")
  void reassignSameGrade() {
    jdbc.update(
        "UPDATE member SET grade_code = 'GOOD', grade_locked_until = ? WHERE id = ?",
        tomorrow,
        userId);
    LocalDate extended = tomorrow.plusDays(30);

    service.assign(userId, new GradeAssignRequest("GOOD", REASON, extended), adminId);

    Map<String, Object> member =
        jdbc.queryForMap("SELECT grade_code, grade_locked_until FROM member WHERE id = ?", userId);
    assertThat(member.get("grade_code")).isEqualTo("GOOD");
    assertThat(member.get("grade_locked_until").toString()).isEqualTo(extended.toString());
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT before_grade, after_grade, change_type, locked_until FROM grade_history"
                + " WHERE member_id = ?",
            userId);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).get("before_grade")).isEqualTo("GOOD");
    assertThat(rows.get(0).get("after_grade")).isEqualTo("GOOD");
    assertThat(rows.get(0).get("change_type")).isEqualTo("MANUAL");
    assertThat(rows.get(0).get("locked_until").toString()).isEqualTo(extended.toString());
  }

  @Test
  @DisplayName(
      "[MEM-08] SPROUT이고 grade_locked_until NULL인 회원을 GOOD, 내일 lockedUntil, 사유로 지정하면 member_history에 GRADE와 gradeCode·lockedUntil before·after가 남는다")
  void recordsGradeMemberHistory() {
    service.assign(userId, new GradeAssignRequest("GOOD", REASON, tomorrow), adminId);

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT admin_id, action, reason, changes, created_at FROM member_history"
                + " WHERE member_id = ?",
            userId);
    assertThat(rows).hasSize(1);
    Map<String, Object> row = rows.get(0);
    assertThat(((Number) row.get("admin_id")).longValue()).isEqualTo(adminId);
    assertThat(row.get("action")).isEqualTo("GRADE");
    assertThat(row.get("reason")).isEqualTo(REASON);
    assertThat(row.get("created_at")).isNotNull();
    JsonNode expected =
        json.readTree(
            "{\"gradeCode\":{\"before\":\"SPROUT\",\"after\":\"GOOD\"},"
                + "\"lockedUntil\":{\"before\":null,\"after\":\"%s\"}}".formatted(tomorrow));
    assertThat(json.readTree(row.get("changes").toString())).isEqualTo(expected);
  }

  @Test
  @DisplayName("[MEM-08] 등급과 만료일이 같은 재지정도 member_history GRADE의 changes에 두 키를 before = after로 넣는다")
  void sameValuesKeepBothKeys() {
    jdbc.update(
        "UPDATE member SET grade_code = 'GOOD', grade_locked_until = ? WHERE id = ?",
        tomorrow,
        userId);

    service.assign(userId, new GradeAssignRequest("GOOD", REASON, tomorrow), adminId);

    String changes =
        jdbc.queryForObject(
            "SELECT changes FROM member_history WHERE member_id = ? AND action = 'GRADE'",
            String.class,
            userId);
    JsonNode expected =
        json.readTree(
            "{\"gradeCode\":{\"before\":\"GOOD\",\"after\":\"GOOD\"},"
                + "\"lockedUntil\":{\"before\":\"%s\",\"after\":\"%s\"}}"
                    .formatted(tomorrow, tomorrow));
    assertThat(json.readTree(changes)).isEqualTo(expected);
  }
}
