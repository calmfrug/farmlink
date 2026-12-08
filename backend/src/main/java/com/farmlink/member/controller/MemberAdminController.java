package com.farmlink.member.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.service.MemberAdminService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MemberAdminController {

  private final MemberAdminService service;

  public MemberAdminController(MemberAdminService service) {
    this.service = service;
  }

  @GetMapping("/api/admin/members")
  PageResponse<MemberAdminDetail> search(
      @Valid AdminMemberSearchRequest request, @Valid PageRequest page) {
    return service.search(request, page);
  }

  @GetMapping("/api/admin/members/{id}")
  MemberAdminDetail get(@PathVariable Long id) {
    return service.get(id);
  }
}
