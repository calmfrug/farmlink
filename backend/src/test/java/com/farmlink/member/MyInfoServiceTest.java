package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.PatchField;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.dto.ChangePasswordRequest;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.dto.UpdateMemberRequest;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class MyInfoServiceTest extends IntegrationTestBase {

  @Autowired MemberService memberService;
  @Autowired MemberAccountService accountService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired MemberMapper mapper;
  @Autowired CommonCodeService commonCodeService;

  @Test
  @DisplayName("[MEM-03] 잠근 뒤 읽은 회원 상태가 SUSPENDED이면 updateMe는 409 INVALID_STATE이고 값이 바뀌지 않는다")
  void updateMeSuspended() {
    long id = MemberFixture.insert(jdbc, passwordEncoder, "s@farm.com", "USER", "SUSPENDED");
    UpdateMemberRequest request =
        new UpdateMemberRequest(PatchField.of("박농부"), PatchField.absent(), PatchField.absent());

    assertThatThrownBy(() -> memberService.updateMe(id, request))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    assertThat(jdbc.queryForObject("SELECT name FROM member WHERE id = ?", String.class, id))
        .isEqualTo("김농부");
  }

  @Test
  @DisplayName("[MEM-03] 잠근 뒤 읽은 회원 상태가 SUSPENDED이면 빈 본문 updateMe도 409 INVALID_STATE다")
  void updateMeSuspendedEmptyBody() {
    long id = MemberFixture.insert(jdbc, passwordEncoder, "s@farm.com", "USER", "SUSPENDED");
    UpdateMemberRequest request =
        new UpdateMemberRequest(PatchField.absent(), PatchField.absent(), PatchField.absent());

    assertThatThrownBy(() -> memberService.updateMe(id, request))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }

  @Test
  @DisplayName("[MEM-03] 회원 상태가 WITHDRAWN이면 checkPasswordChange는 409 INVALID_STATE다")
  void changePasswordWithdrawn() {
    long id = MemberFixture.insert(jdbc, passwordEncoder, "w@farm.com", "USER", "WITHDRAWN");
    String before =
        jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, id);

    assertThatThrownBy(() ->
            accountService.checkPasswordChange(
                id, new ChangePasswordRequest(MemberFixture.PASSWORD, "newfarm5678"), "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    assertThat(jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, id))
        .isEqualTo(before);
  }

  @Test
  @DisplayName("[MEM-03] 잠근 뒤 읽은 회원 상태가 SUSPENDED이면 changePassword는 409 INVALID_STATE이고 비밀번호가 그대로다")
  void changePasswordSuspendedAfterLock() {
    long id = MemberFixture.insert(jdbc, passwordEncoder, "s@farm.com", "USER", "SUSPENDED");
    String before =
        jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, id);

    assertThatThrownBy(() -> memberService.changePassword(id, before, "new-hash"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    assertThat(jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, id))
        .isEqualTo(before);
  }

  @Test
  @DisplayName("[MEM-01] 비활성 지역 코드면 signup은 해시를 받은 뒤에도 400 INVALID_INPUT이다")
  void signupChecksRegionAgain() {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '46'");
    SignupRequest request =
        new SignupRequest(
            "region@farm.com", "farmpass1234", "김농부", "010-1234-5678", "46", true, true);

    assertThatThrownBy(() -> memberService.signup(request, "hash"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_INPUT));
  }

  @Test
  @DisplayName(
      "[MEM-13] otp-required가 참이면 인증 앱을 등록하지 않은 관리자만 otpSetupRequired가 true이고, 등록한 관리자와 일반회원은 false다")
  void otpSetupRequiredForUnregisteredAdmin() {
    long admin =
        MemberFixture.insert(jdbc, passwordEncoder, "otp-admin@farm.com", "ADMIN", "ACTIVE");
    long registered =
        MemberFixture.insert(jdbc, passwordEncoder, "otp-registered@farm.com", "ADMIN", "ACTIVE");
    jdbc.update("UPDATE member SET otp_secret = X'00' WHERE id = ?", registered);
    long user = MemberFixture.insert(jdbc, passwordEncoder, "otp-user@farm.com", "USER", "ACTIVE");
    MemberService required = serviceWith(new AdminOtpProperties(true));
    MemberService notRequired = serviceWith(new AdminOtpProperties(false));

    assertThat(required.getMe(admin).otpSetupRequired()).isTrue();
    assertThat(notRequired.getMe(admin).otpSetupRequired()).isFalse();
    assertThat(required.getMe(user).otpSetupRequired()).isFalse();
    assertThat(required.getMe(registered).otpSetupRequired()).isFalse();
  }

  private MemberService serviceWith(AdminOtpProperties otpProperties) {
    return new MemberService(
        mapper,
        mock(MemberHistoryMapper.class),
        commonCodeService,
        Clock.systemDefaultZone(),
        List.of(),
        event -> {},
        otpProperties);
  }

  @Test
  @DisplayName("[MEM-03] updateMe는 주입된 Clock 시각을 updated_at에 기록한다")
  void updateMeWritesClockTime() {
    long id = MemberFixture.insert(jdbc, passwordEncoder, "c@farm.com", "USER", "ACTIVE");
    Clock fixed = Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
    MemberService service =
        new MemberService(
            mapper,
            mock(MemberHistoryMapper.class),
            commonCodeService,
            fixed,
            List.of(),
            event -> {},
            new AdminOtpProperties(false));

    service.updateMe(
        id,
        new UpdateMemberRequest(PatchField.of("박농부"), PatchField.absent(), PatchField.absent()));

    assertThat(
            jdbc.queryForObject(
                "SELECT updated_at FROM member WHERE id = ?", LocalDateTime.class, id))
        .isEqualTo(LocalDateTime.of(2030, 1, 2, 12, 4, 5));
  }

  @Test
  @DisplayName("[MEM-03] changePassword는 주입된 Clock 시각을 updated_at에 기록한다")
  void changePasswordWritesClockTime() {
    long id = MemberFixture.insert(jdbc, passwordEncoder, "p@farm.com", "USER", "ACTIVE");
    Clock fixed = Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
    MemberService service =
        new MemberService(
            mapper,
            mock(MemberHistoryMapper.class),
            commonCodeService,
            fixed,
            List.of(),
            event -> {},
            new AdminOtpProperties(false));

    service.changePassword(id, service.getActivePasswordHash(id), "new-hash");

    assertThat(
            jdbc.queryForObject(
                "SELECT updated_at FROM member WHERE id = ?", LocalDateTime.class, id))
        .isEqualTo(LocalDateTime.of(2030, 1, 2, 12, 4, 5));
  }

  @Test
  @DisplayName("[MEM-01] signup은 member.created_at과 updated_at에 주입된 Clock 시각을 기록한다")
  void signupUsesClock() {
    Clock fixed = Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
    MemberService service =
        new MemberService(
            mapper,
            mock(MemberHistoryMapper.class),
            commonCodeService,
            fixed,
            List.of(),
            event -> {},
            new AdminOtpProperties(false));

    long id =
        service
            .signup(
                new SignupRequest(
                    "clock@farm.com", "farmpass1234", "김농부", "010-1234-5678", null, true, true),
                "hash")
            .id();

    assertThat(
            jdbc.queryForList(
                "SELECT created_at FROM member WHERE id = ? UNION ALL SELECT updated_at FROM member WHERE id = ?",
                LocalDateTime.class,
                id,
                id))
        .containsExactly(
            LocalDateTime.of(2030, 1, 2, 12, 4, 5), LocalDateTime.of(2030, 1, 2, 12, 4, 5));
  }
}
