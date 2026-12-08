package com.farmlink.member.controller;

import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.service.MemberService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

  private final MemberService memberService;

  public AuthController(MemberService memberService) {
    this.memberService = memberService;
  }

  /** 세션을 만들지 않는다. 로그인은 따로 한다. */
  @PostMapping("/api/auth/signup")
  @ResponseStatus(HttpStatus.CREATED)
  MemberMe signup(@Valid @RequestBody SignupRequest request) {
    return memberService.signup(request);
  }
}
