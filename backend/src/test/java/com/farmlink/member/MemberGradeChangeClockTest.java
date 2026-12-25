package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.PasswordAttempts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class MemberGradeChangeClockTest extends IntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2030, 1, 2, 12, 4, 5);
  private static final LocalDate LOCKED_UNTIL = LocalDate.of(2030, 2, 1);

  @Autowired MemberMapper mapper;
  @Autowired MemberHistoryMapper historyMapper;
  @Autowired MemberService memberService;
  @Autowired CommonCodeService commonCodeService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  @Test
  @DisplayName(
      "[GRD-03] changeGrade는 grade_code·grade_locked_until을 바꾸고 updated_at에 주입된 Clock 시각을 기록한다")
  void changeGradeUsesClock() {
    long userId = MemberFixture.insert(jdbc, passwordEncoder, "u@farm.com", "USER", "ACTIVE");
    MemberService service =
        new MemberService(
            mapper,
            historyMapper,
            commonCodeService,
            FIXED,
            List.of(),
            event -> {},
            new AdminOtpProperties(false));

    service.changeGrade(userId, "GOOD", LOCKED_UNTIL);

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT grade_code, grade_locked_until, updated_at FROM member WHERE id = ?", userId);
    assertThat(row.get("grade_code")).isEqualTo("GOOD");
    assertThat(row.get("grade_locked_until").toString()).isEqualTo(LOCKED_UNTIL.toString());
    assertThat(row.get("updated_at")).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName(
      "[GRD-02] changeGrades는 ids의 grade_code와 updated_at에 주입된 Clock 시각을 기록하고 grade_locked_until은 유지한다")
  void changeGradesUsesClock() {
    long first = MemberFixture.insert(jdbc, passwordEncoder, "cg1@farm.com", "USER", "ACTIVE");
    long second = MemberFixture.insert(jdbc, passwordEncoder, "cg2@farm.com", "USER", "ACTIVE");
    jdbc.update(
        "UPDATE member SET grade_code = 'NORMAL', grade_locked_until = ? WHERE id = ?",
        LOCKED_UNTIL,
        first);
    MemberService service =
        new MemberService(
            mapper,
            historyMapper,
            commonCodeService,
            FIXED,
            List.of(),
            event -> {},
            new AdminOtpProperties(false));

    service.changeGrades(List.of(first, second), "GOOD");

    Map<String, Object> firstRow =
        jdbc.queryForMap(
            "SELECT grade_code, grade_locked_until, updated_at FROM member WHERE id = ?", first);
    assertThat(firstRow.get("grade_code")).isEqualTo("GOOD");
    assertThat(firstRow.get("grade_locked_until").toString()).isEqualTo(LOCKED_UNTIL.toString());
    assertThat(firstRow.get("updated_at")).isEqualTo(NOW_KST);
    Map<String, Object> secondRow =
        jdbc.queryForMap(
            "SELECT grade_code, grade_locked_until, updated_at FROM member WHERE id = ?", second);
    assertThat(secondRow.get("grade_code")).isEqualTo("GOOD");
    assertThat(secondRow.get("grade_locked_until")).isNull();
    assertThat(secondRow.get("updated_at")).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[MEM-08] recordGradeAssigned는 member_history GRADE의 created_at에 주입된 Clock 시각을 기록한다")
  void recordGradeAssignedUsesClock() {
    long adminId = MemberFixture.insert(jdbc, passwordEncoder, "a@farm.com", "ADMIN", "ACTIVE");
    long userId = MemberFixture.insert(jdbc, passwordEncoder, "u@farm.com", "USER", "ACTIVE");
    MemberAdminService service =
        new MemberAdminService(
            mapper,
            historyMapper,
            memberService,
            commonCodeService,
            JsonMapper.builder().build(),
            FIXED,
            mock(ApplicationEventPublisher.class),
            mock(AdminAccessLogService.class),
            PasswordAttempts.limiter());

    service.recordGradeAssigned(
        userId, "SPROUT", "GOOD", null, LOCKED_UNTIL, "우수 활동 회원으로 지정합니다.", adminId);

    assertThat(
            jdbc.queryForObject(
                "SELECT created_at FROM member_history WHERE member_id = ? AND action = 'GRADE'",
                LocalDateTime.class,
                userId))
        .isEqualTo(NOW_KST);
  }
}
