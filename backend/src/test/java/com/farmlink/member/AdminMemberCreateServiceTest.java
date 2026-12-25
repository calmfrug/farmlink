package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.AdminMemberCreateRequest;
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
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class AdminMemberCreateServiceTest extends IntegrationTestBase {

  @Autowired MemberMapper mapper;
  @Autowired MemberHistoryMapper historyMapper;
  @Autowired MemberService memberService;
  @Autowired CommonCodeService commonCodeService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  @Test
  @DisplayName("[MEM-07] create는 member와 member_history의 시각에 주입된 Clock 시각을 기록한다")
  void createUsesClock() {
    long adminId = MemberFixture.insert(jdbc, passwordEncoder, "a@farm.com", "ADMIN", "ACTIVE");
    Clock fixed = Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
    MemberAdminService service =
        new MemberAdminService(
            mapper,
            historyMapper,
            memberService,
            commonCodeService,
            JsonMapper.builder().build(),
            fixed,
            Mockito.mock(ApplicationEventPublisher.class),
            Mockito.mock(AdminAccessLogService.class),
            PasswordAttempts.limiter());

    var created =
        service.create(
            new AdminMemberCreateRequest(
                "new@farm.com",
                "farm5678",
                "박농부",
                "010-1111-2222",
                null,
                MemberType.USER,
                "오프라인 신청"),
            "hashed",
            adminId);

    LocalDateTime expected = LocalDateTime.of(2030, 1, 2, 12, 4, 5);
    assertThat(
            jdbc.queryForObject(
                "SELECT updated_at FROM member WHERE id = ?", LocalDateTime.class, created.id()))
        .isEqualTo(expected);
    assertThat(
            jdbc.queryForObject(
                "SELECT created_at FROM member_history WHERE member_id = ?",
                LocalDateTime.class,
                created.id()))
        .isEqualTo(expected);
  }
}
