package com.farmlink.grade.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.grade.dto.GradeHistoryItem;
import com.farmlink.grade.dto.GradeProgress;
import com.farmlink.grade.service.GradeService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GradeController {

  private final GradeService gradeService;

  public GradeController(GradeService gradeService) {
    this.gradeService = gradeService;
  }

  @GetMapping("/api/members/me/grade-history")
  PageResponse<GradeHistoryItem> myGradeHistory(
      @AuthenticationPrincipal LoginMember login, @Valid PageRequest page) {
    return gradeService.getHistory(login.id(), page);
  }

  @GetMapping("/api/members/me/grade-progress")
  GradeProgress myGradeProgress(@AuthenticationPrincipal LoginMember login) {
    return gradeService.getProgress(login.id());
  }
}
