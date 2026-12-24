package com.farmlink.member.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.security.LoginMember;
import com.farmlink.member.dto.AdminMemberCreateRequest;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.member.dto.AdminMemberUpdateRequest;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.dto.MemberHistoryItem;
import com.farmlink.member.dto.TemporaryPassword;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.member.service.MemberAdminService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MemberAdminController {

  private final MemberAdminService service;
  private final MemberAccountService accountService;

  public MemberAdminController(MemberAdminService service, MemberAccountService accountService) {
    this.service = service;
    this.accountService = accountService;
  }

  @GetMapping("/api/admin/members")
  PageResponse<MemberAdminDetail> search(
      @Valid AdminMemberSearchRequest request, @Valid PageRequest page) {
    return service.search(request, page);
  }

  @PostMapping("/api/admin/members")
  @ResponseStatus(HttpStatus.CREATED)
  MemberAdminDetail create(
      @Valid @RequestBody AdminMemberCreateRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return accountService.createByAdmin(request, login.id());
  }

  @PatchMapping("/api/admin/members/{id}")
  MemberAdminDetail update(
      @PathVariable Long id,
      @RequestBody AdminMemberUpdateRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return service.update(id, request, login.id());
  }

  @GetMapping("/api/admin/members/{id}/history")
  PageResponse<MemberHistoryItem> history(@PathVariable Long id, @Valid PageRequest page) {
    return service.getHistory(id, page);
  }

  @GetMapping("/api/admin/members/{id}")
  MemberAdminDetail get(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return service.get(id, login.id());
  }

  @PostMapping("/api/admin/members/{id}/suspend")
  MemberAdminDetail suspend(
      @PathVariable Long id,
      @Valid @RequestBody ReasonRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return service.suspend(id, request, login.id());
  }

  @PostMapping("/api/admin/members/{id}/resume")
  MemberAdminDetail resume(
      @PathVariable Long id,
      @Valid @RequestBody ReasonRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return service.resume(id, request, login.id());
  }

  @PostMapping("/api/admin/members/{id}/withdraw")
  MemberAdminDetail withdraw(
      @PathVariable Long id,
      @Valid @RequestBody ReasonRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return service.withdraw(id, request, login.id());
  }

  @PostMapping("/api/admin/members/{id}/reset-password")
  TemporaryPassword resetPassword(
      @PathVariable Long id,
      @Valid @RequestBody ReasonRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return accountService.issueTemporaryPassword(id, request, login.id());
  }

  @DeleteMapping("/api/admin/members/{id}/password-reset-request")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void dismissPasswordReset(
      @PathVariable Long id,
      @Valid @RequestBody ReasonRequest request,
      @AuthenticationPrincipal LoginMember login) {
    service.dismissPasswordReset(id, request, login.id());
  }
}
