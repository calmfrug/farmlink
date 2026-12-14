package com.farmlink.member.controller;

import com.farmlink.common.security.LoginMember;
import com.farmlink.common.security.LoginSessionHandler;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.dto.PasswordResetRequest;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.service.AuthService;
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

  private final MemberService memberService;
  private final AuthService authService;
  private final LoginSessionHandler loginSessionHandler;

  public AuthController(
      MemberService memberService,
      AuthService authService,
      LoginSessionHandler loginSessionHandler) {
    this.memberService = memberService;
    this.authService = authService;
    this.loginSessionHandler = loginSessionHandler;
  }

  @PostMapping("/api/auth/signup")
  @ResponseStatus(HttpStatus.CREATED)
  MemberMe signup(@Valid @RequestBody SignupRequest request) {
    return memberService.signup(request);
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
    MemberMe me = authService.login(request);
    loginSessionHandler.establish(
        new LoginMember(me.id(), me.memberType().name()), httpRequest, httpResponse);
    return me;
  }
}
