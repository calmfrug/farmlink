package com.farmlink.seeker.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.security.LoginMember;
import com.farmlink.seeker.domain.SeekerPostStatus;
import com.farmlink.seeker.dto.SeekerPostDetail;
import com.farmlink.seeker.dto.SeekerPostSummary;
import com.farmlink.seeker.service.SeekerPostService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminSeekerPostController {

  private final SeekerPostService seekerPostService;

  public AdminSeekerPostController(SeekerPostService seekerPostService) {
    this.seekerPostService = seekerPostService;
  }

  @GetMapping("/api/admin/seeker-posts")
  PageResponse<SeekerPostSummary> list(
      @RequestParam(required = false) SeekerPostStatus status,
      @RequestParam(required = false) String keyword,
      @RequestParam(defaultValue = "false") boolean blinded,
      @Valid PageRequest page) {
    return seekerPostService.listForAdmin(status, keyword, blinded, page);
  }

  @PostMapping("/api/admin/seeker-posts/{id}/unblind")
  SeekerPostDetail unblind(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return seekerPostService.unblind(id, login.id());
  }

  @PostMapping("/api/admin/seeker-posts/{id}/hide")
  SeekerPostDetail hide(
      @PathVariable Long id,
      @Valid @RequestBody ReasonRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return seekerPostService.hide(id, request, login.id());
  }
}
