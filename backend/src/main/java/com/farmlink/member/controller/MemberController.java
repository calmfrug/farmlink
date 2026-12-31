package com.farmlink.member.controller;

import com.farmlink.common.security.CurrentSessionLogout;
import com.farmlink.common.security.LoginMember;
import com.farmlink.common.security.LoginSessionHandler;
import com.farmlink.common.security.MemberSessionExpirer;
import com.farmlink.member.dto.ChangePasswordRequest;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.dto.MemberProfile;
import com.farmlink.member.dto.UpdateMemberRequest;
import com.farmlink.member.dto.WithdrawRequest;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.member.service.MemberAccountService.CheckedPasswordChange;
import com.farmlink.member.service.MemberService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MemberController {

  private final MemberService memberService;
  private final MemberAccountService accountService;
  private final MemberSessionExpirer sessionExpirer;
  private final CurrentSessionLogout currentSessionLogout;
  private final LoginSessionHandler loginSessionHandler;

  public MemberController(
      MemberService memberService,
      MemberAccountService accountService,
      MemberSessionExpirer sessionExpirer,
      CurrentSessionLogout currentSessionLogout,
      LoginSessionHandler loginSessionHandler) {
    this.memberService = memberService;
    this.accountService = accountService;
    this.sessionExpirer = sessionExpirer;
    this.currentSessionLogout = currentSessionLogout;
    this.loginSessionHandler = loginSessionHandler;
  }

  @GetMapping("/api/members/me")
  MemberMe getMe(@AuthenticationPrincipal LoginMember login) {
    return memberService.getMe(login.id());
  }

  @GetMapping("/api/members/{id}/profile")
  MemberProfile getProfile(@PathVariable Long id) {
    return memberService.getProfile(id);
  }

  @PatchMapping("/api/members/me")
  MemberMe updateMe(
      @AuthenticationPrincipal LoginMember login, @RequestBody UpdateMemberRequest request) {
    return memberService.updateMe(login.id(), request);
  }

  @PatchMapping("/api/members/me/password")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changePassword(
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody ChangePasswordRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse httpResponse) {
    CheckedPasswordChange checked =
        accountService.checkPasswordChange(login.id(), request, ClientIp.of(httpRequest));
    String keptSessionId =
        loginSessionHandler.refreshAfter(
            () ->
                new LoginMember(
                    login.id(),
                    login.memberType(),
                    accountService.changePassword(login.id(), checked),
                    false,
                    login.otpSetupRequired()),
            httpRequest,
            httpResponse);
    sessionExpirer.expireOtherSessions(login.id(), keptSessionId);
  }

  @DeleteMapping("/api/members/me")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void withdraw(
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody WithdrawRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse httpResponse) {
    accountService.withdraw(login.id(), request, ClientIp.of(httpRequest));
    currentSessionLogout.logout(httpRequest, httpResponse);
  }
}
