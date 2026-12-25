package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.PatchField;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.dto.AdminMemberUpdateRequest;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.PasswordAttempts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class AdminMemberUpdateServiceTest extends IntegrationTestBase {

  @Autowired MemberMapper mapper;
  @Autowired MemberHistoryMapper historyMapper;
  @Autowired MemberService memberService;
  @Autowired CommonCodeService commonCodeService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  @Test
  @DisplayName("[MEM-08] update는 member_history의 created_at에 주입된 Clock 시각을 기록한다")
  void historyCreatedAtUsesClock() {
    long adminId = MemberFixture.insert(jdbc, passwordEncoder, "a@farm.com", "ADMIN", "ACTIVE");
    long userId = MemberFixture.insert(jdbc, passwordEncoder, "u@farm.com", "USER", "ACTIVE");
    Clock fixed = Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
    MemberAdminService service =
        new MemberAdminService(
            mapper,
            historyMapper,
            memberService,
            commonCodeService,
            JsonMapper.builder().build(),
            fixed,
            org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class),
            org.mockito.Mockito.mock(AdminAccessLogService.class),
            PasswordAttempts.limiter());

    service.update(
        userId,
        new AdminMemberUpdateRequest(
            PatchField.of("박농부"), PatchField.absent(), PatchField.absent(), "정정 요청"),
        adminId);

    assertThat(
            jdbc.queryForObject(
                "SELECT created_at FROM member_history WHERE member_id = ?",
                LocalDateTime.class,
                userId))
        .isEqualTo(LocalDateTime.of(2030, 1, 2, 12, 4, 5));
  }

  @Test
  @DisplayName(
      "[MEM-06] suspend와 resume은 member.updated_at과 member_history.created_at에 주입된 Clock 시각을 기록한다")
  void suspendAndResumeUseClock() {
    long adminId = MemberFixture.insert(jdbc, passwordEncoder, "a@farm.com", "ADMIN", "ACTIVE");
    long userId = MemberFixture.insert(jdbc, passwordEncoder, "u@farm.com", "USER", "ACTIVE");
    Clock fixed = Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
    MemberAdminService service =
        new MemberAdminService(
            mapper,
            historyMapper,
            memberService,
            commonCodeService,
            JsonMapper.builder().build(),
            fixed,
            org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class),
            org.mockito.Mockito.mock(AdminAccessLogService.class),
            PasswordAttempts.limiter());
    LocalDateTime expected = LocalDateTime.of(2030, 1, 2, 12, 4, 5);

    service.suspend(userId, new ReasonRequest("허위 정보로 가입한 사실이 확인됨"), adminId);

    assertThat(updatedAt(userId)).isEqualTo(expected);
    assertThat(historyCreatedAts(userId, "SUSPEND")).containsExactly(expected);

    jdbc.update("UPDATE member SET updated_at = '2000-01-01 00:00:00' WHERE id = ?", userId);
    service.resume(userId, new ReasonRequest("소명이 확인되어 해제함"), adminId);

    assertThat(updatedAt(userId)).isEqualTo(expected);
    assertThat(historyCreatedAts(userId, "RESUME")).containsExactly(expected);
  }

  private LocalDateTime updatedAt(long memberId) {
    return jdbc.queryForObject(
        "SELECT updated_at FROM member WHERE id = ?", LocalDateTime.class, memberId);
  }

  private java.util.List<LocalDateTime> historyCreatedAts(long memberId, String action) {
    return jdbc.queryForList(
        "SELECT created_at FROM member_history WHERE member_id = ? AND action = ?",
        LocalDateTime.class,
        memberId,
        action);
  }
}
