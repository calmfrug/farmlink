package com.farmlink.member.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.security.LoginMember;
import com.farmlink.common.security.LoginSessionHandler;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.service.AuthService;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.member.service.MemberService;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AuthControllerOtpTest {

  private final AuthService authService = mock(AuthService.class);
  private final LoginSessionHandler sessionHandler = mock(LoginSessionHandler.class);
  private final AuthController controller =
      new AuthController(
          mock(MemberService.class), mock(MemberAccountService.class), authService, sessionHandler);

  @Test
  @DisplayName("[MEM-13] 로그인 성공은 MemberMe의 otpSetupRequired를 세션의 LoginMember에 담는다")
  void sessionCarriesOtpSetupRequired() {
    MemberMe me =
        new MemberMe(
            1L,
            "admin@farm.com",
            "관리자",
            null,
            null,
            null,
            MemberType.ADMIN,
            MemberStatus.ACTIVE,
            null,
            null,
            null,
            OffsetDateTime.parse("2030-01-02T12:04:05+09:00"),
            false,
            true);
    when(authService.login(any(), any())).thenReturn(new LoginResult.LoggedIn(me, 3));

    controller.login(
        new LoginRequest("admin@farm.com", "farm1234", null),
        new MockHttpServletRequest(),
        new MockHttpServletResponse());

    verify(sessionHandler)
        .establish(eq(new LoginMember(1L, "ADMIN", 3, false, true)), any(), any());
  }
}
