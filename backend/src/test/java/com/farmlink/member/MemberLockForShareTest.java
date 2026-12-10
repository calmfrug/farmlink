package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.crypto.password.PasswordEncoder;

class MemberLockForShareTest {

  private static final long ACTOR_ID = 3L;
  private static final long OTHER_ID = 5L;

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberService service =
      new MemberService(
          mapper,
          mock(MemberHistoryMapper.class),
          mock(CommonCodeService.class),
          mock(PasswordEncoder.class),
          Clock.systemUTC(),
          List.of(),
          event -> {});

  @Test
  @DisplayName("lockForShare(ids, activeId)는 activeId가 ACTIVE면 잠근 회원을 id 오름차순으로 돌려준다")
  void activeReturnsLocks() {
    MemberLock actor = new MemberLock(ACTOR_ID, MemberType.USER, MemberStatus.ACTIVE);
    MemberLock other = new MemberLock(OTHER_ID, MemberType.USER, MemberStatus.SUSPENDED);
    when(mapper.lockRowForShare(ACTOR_ID)).thenReturn(actor);
    when(mapper.lockRowForShare(OTHER_ID)).thenReturn(other);

    assertThat(service.lockForShare(List.of(OTHER_ID, ACTOR_ID), ACTOR_ID))
        .containsExactly(actor, other);
  }

  @ParameterizedTest
  @EnumSource(
      value = MemberStatus.class,
      names = {"SUSPENDED", "WITHDRAWN"})
  @DisplayName("lockForShare(ids, activeId)는 잠근 뒤 activeId가 정지·탈퇴면 409 INVALID_STATE다")
  void notActiveIsInvalidState(MemberStatus status) {
    when(mapper.lockRowForShare(ACTOR_ID))
        .thenReturn(new MemberLock(ACTOR_ID, MemberType.USER, status));
    when(mapper.lockRowForShare(OTHER_ID))
        .thenReturn(new MemberLock(OTHER_ID, MemberType.USER, MemberStatus.ACTIVE));

    assertInvalidState(List.of(ACTOR_ID, OTHER_ID));
  }

  @Test
  @DisplayName("lockForShare(ids, activeId)는 activeId 행이 없으면 409 INVALID_STATE다")
  void missingIsInvalidState() {
    when(mapper.lockRowForShare(OTHER_ID))
        .thenReturn(new MemberLock(OTHER_ID, MemberType.USER, MemberStatus.ACTIVE));

    assertInvalidState(List.of(ACTOR_ID, OTHER_ID));
  }

  private void assertInvalidState(List<Long> ids) {
    assertThatThrownBy(() -> service.lockForShare(ids, ACTOR_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }
}
