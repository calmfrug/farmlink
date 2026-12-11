package com.farmlink.grade.controller;

import com.farmlink.common.security.LoginMember;
import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.service.GradeService;
import com.farmlink.member.dto.MemberAdminDetail;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GradeAdminController {

  private final GradeService gradeService;

  public GradeAdminController(GradeService gradeService) {
    this.gradeService = gradeService;
  }

  @PutMapping("/api/admin/members/{id}/grade")
  MemberAdminDetail assignGrade(
      @PathVariable Long id,
      @Valid @RequestBody GradeAssignRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return gradeService.assign(id, request, login.id());
  }
}
