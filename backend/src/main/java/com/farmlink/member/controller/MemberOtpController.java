package com.farmlink.member.controller;

import com.farmlink.common.security.LoginMember;
import com.farmlink.common.security.LoginSessionHandler;
import com.farmlink.member.dto.OtpConfirmRequest;
import com.farmlink.member.dto.OtpSetup;
import com.farmlink.member.service.MemberOtpService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MemberOtpController {

  private final MemberOtpService otpService;
  private final LoginSessionHandler loginSessionHandler;

  public MemberOtpController(MemberOtpService otpService, LoginSessionHandler loginSessionHandler) {
    this.otpService = otpService;
    this.loginSessionHandler = loginSessionHandler;
  }

  @PostMapping("/api/admin/otp")
  OtpSetup begin(@AuthenticationPrincipal LoginMember login) {
    return otpService.begin(login.id());
  }

  @PostMapping("/api/admin/otp/confirm")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void confirm(
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody OtpConfirmRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse httpResponse) {
    otpService.confirm(login.id(), request.code());
    loginSessionHandler.refresh(
        new LoginMember(
            login.id(),
            login.memberType(),
            login.credentialVersion(),
            login.passwordChangeRequired(),
            false),
        httpRequest,
        httpResponse);
  }
}
