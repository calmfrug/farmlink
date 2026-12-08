package com.farmlink.member.controller;

import com.farmlink.common.security.LoginMember;
import com.farmlink.member.dto.ChangePasswordRequest;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.dto.UpdateMemberRequest;
import com.farmlink.member.service.MemberService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MemberController {

  private final MemberService memberService;

  public MemberController(MemberService memberService) {
    this.memberService = memberService;
  }

  @GetMapping("/api/members/me")
  MemberMe getMe(@AuthenticationPrincipal LoginMember login) {
    return memberService.getMe(login.id());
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
      @Valid @RequestBody ChangePasswordRequest request) {
    memberService.changePassword(login.id(), request);
  }
}
