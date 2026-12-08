package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.dto.PatchField;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.dto.ChangePasswordRequest;
import com.farmlink.member.dto.UpdateMemberRequest;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class MyInfoServiceTest extends IntegrationTestBase {

  @Autowired MemberService memberService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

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
  @DisplayName("[MEM-03] 잠근 뒤 읽은 회원 상태가 WITHDRAWN이면 changePassword는 409 INVALID_STATE다")
  void changePasswordWithdrawn() {
    long id = MemberFixture.insert(jdbc, passwordEncoder, "w@farm.com", "USER", "WITHDRAWN");
    String before =
        jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, id);

    assertThatThrownBy(() ->
            memberService.changePassword(
                id, new ChangePasswordRequest(MemberFixture.PASSWORD, "newfarm5678")))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    assertThat(jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, id))
        .isEqualTo(before);
  }
}
