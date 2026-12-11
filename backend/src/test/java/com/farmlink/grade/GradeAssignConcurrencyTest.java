package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.service.GradeService;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class GradeAssignConcurrencyTest extends IntegrationTestBase {

  private static final String REASON_1 = "첫 번째 관리자가 지정합니다.";
  private static final String REASON_2 = "두 번째 관리자가 지정합니다.";

  @Autowired GradeService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired Clock clock;

  private long userId;
  private long admin1Id;
  private long admin2Id;

  @BeforeEach
  void setUp() {
    userId = MemberFixture.insert(jdbc, encoder, "gac-user@farm.com", "USER", "ACTIVE");
    admin1Id = MemberFixture.insert(jdbc, encoder, "gac-admin1@farm.com", "ADMIN", "ACTIVE");
    admin2Id = MemberFixture.insert(jdbc, encoder, "gac-admin2@farm.com", "ADMIN", "ACTIVE");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM grade_history WHERE member_id = ?", userId);
    jdbc.update("DELETE FROM member_history WHERE member_id = ?", userId);
    jdbc.update("DELETE FROM member WHERE email LIKE 'gac-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[GRD-03] 같은 회원에 관리자 둘이 서로 다른 등급으로 동시에 지정하면 둘 다 200이고 등급은 마지막 커밋 값, MANUAL 이력과 GRADE 이력이 각각 2행이다")
  void twoAdminsAssignTogether() throws Exception {
    LocalDate lockedUntil = LocalDate.now(clock).plusDays(7);

    List<MemberAdminDetail> results =
        runTogether(
            () ->
                service.assign(
                    userId, new GradeAssignRequest("GOOD", REASON_1, lockedUntil), admin1Id),
            () ->
                service.assign(
                    userId, new GradeAssignRequest("BEST", REASON_2, lockedUntil), admin2Id));

    assertThat(results).hasSize(2).allMatch(detail -> detail.id().equals(userId));
    List<Map<String, Object>> manual =
        jdbc.queryForList(
            "SELECT before_grade, after_grade FROM grade_history"
                + " WHERE member_id = ? AND change_type = 'MANUAL' ORDER BY id",
            userId);
    assertThat(manual).hasSize(2);
    assertThat(manual)
        .extracting(row -> row.get("after_grade"))
        .containsExactlyInAnyOrder("GOOD", "BEST");
    assertThat(manual.get(0).get("before_grade")).isEqualTo("SPROUT");
    assertThat(manual.get(1).get("before_grade")).isEqualTo(manual.get(0).get("after_grade"));
    assertThat(
            jdbc.queryForObject("SELECT grade_code FROM member WHERE id = ?", String.class, userId))
        .isEqualTo(manual.get(1).get("after_grade"));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_history WHERE member_id = ? AND action = 'GRADE'",
                Integer.class,
                userId))
        .isEqualTo(2);
  }

  @SafeVarargs
  private List<MemberAdminDetail> runTogether(Callable<MemberAdminDetail>... calls)
      throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<MemberAdminDetail> results = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(calls.length)) {
      List<Future<MemberAdminDetail>> futures = new ArrayList<>();
      for (Callable<MemberAdminDetail> call : calls) {
        futures.add(
            executor.submit(() -> {
              start.await();
              return call.call();
            }));
      }
      start.countDown();
      for (Future<MemberAdminDetail> future : futures) {
        results.add(future.get());
      }
    }
    return results;
  }
}
