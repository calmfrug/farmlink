package com.farmlink.member.controller;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.security.LoginMember;
import com.farmlink.common.security.LoginSessionHandler;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.dto.PasswordResetRequest;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.service.AuthService;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.member.service.MemberService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

  private static final String BAD_CREDENTIALS = "이메일 또는 비밀번호가 올바르지 않습니다.";

  private final MemberService memberService;
  private final MemberAccountService accountService;
  private final AuthService authService;
  private final LoginSessionHandler loginSessionHandler;

  public AuthController(
      MemberService memberService,
      MemberAccountService accountService,
      AuthService authService,
      LoginSessionHandler loginSessionHandler) {
    this.memberService = memberService;
    this.accountService = accountService;
    this.authService = authService;
    this.loginSessionHandler = loginSessionHandler;
  }

  @PostMapping("/api/auth/signup")
  @ResponseStatus(HttpStatus.CREATED)
  MemberMe signup(@Valid @RequestBody SignupRequest request, HttpServletRequest httpRequest) {
    return accountService.signup(request, ClientIp.of(httpRequest));
  }

  @PostMapping("/api/auth/password-reset-request")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void requestPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
    memberService.requestPasswordReset(request);
  }

  @PostMapping("/api/auth/login")
  MemberMe login(
      @Valid @RequestBody LoginRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse httpResponse) {
    LoginResult.LoggedIn loggedIn =
        switch (authService.login(request, ClientIp.of(httpRequest))) {
          case LoginResult.LoggedIn success -> success;
          case LoginResult.BadCredentials bad ->
              throw new BusinessException(ErrorCode.UNAUTHORIZED, BAD_CREDENTIALS);
          case LoginResult.Locked locked -> throw new BusinessException(ErrorCode.LOGIN_LOCKED);
          case LoginResult.Suspended suspended ->
              throw new BusinessException(ErrorCode.ACCOUNT_SUSPENDED);
          case LoginResult.PasswordExpired expired ->
              throw new BusinessException(ErrorCode.TEMPORARY_PASSWORD_EXPIRED);
          case LoginResult.OtpRequired required ->
              throw new BusinessException(ErrorCode.OTP_REQUIRED);
          case LoginResult.OtpInvalid invalid -> throw new BusinessException(ErrorCode.OTP_INVALID);
        };
    MemberMe me = loggedIn.member();
    loginSessionHandler.establish(
        new LoginMember(
            me.id(),
            me.memberType().name(),
            loggedIn.credentialVersion(),
            me.passwordChangeRequired(),
            me.otpSetupRequired()),
        httpRequest,
        httpResponse);
    return me;
  }
}
