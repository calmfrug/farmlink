package com.farmlink.seeker.controller;

import com.farmlink.common.dto.CursorPage;
import com.farmlink.common.dto.CursorRequest;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.job.dto.Viewer;
import com.farmlink.seeker.domain.SeekerPostStatus;
import com.farmlink.seeker.dto.SeekerPostDetail;
import com.farmlink.seeker.dto.SeekerPostRequest;
import com.farmlink.seeker.dto.SeekerPostSearchRequest;
import com.farmlink.seeker.dto.SeekerPostSummary;
import com.farmlink.seeker.dto.SeekerPostUpdateRequest;
import com.farmlink.seeker.service.SeekerPostService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SeekerPostController {

  private final SeekerPostService seekerPostService;

  public SeekerPostController(SeekerPostService seekerPostService) {
    this.seekerPostService = seekerPostService;
  }

  @PostMapping("/api/seeker-posts")
  @ResponseStatus(HttpStatus.CREATED)
  SeekerPostDetail create(
      @AuthenticationPrincipal LoginMember login, @Valid @RequestBody SeekerPostRequest request) {
    return seekerPostService.create(login.id(), request);
  }

  @GetMapping("/api/seeker-posts")
  CursorPage<SeekerPostSummary> search(
      @AuthenticationPrincipal LoginMember login,
      @Valid SeekerPostSearchRequest request,
      @Valid CursorRequest page) {
    return seekerPostService.search(request, viewer(login), page);
  }

  @GetMapping("/api/seeker-posts/{id:\\d+}")
  SeekerPostDetail get(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return seekerPostService.get(id, viewer(login));
  }

  @GetMapping("/api/seeker-posts/mine")
  PageResponse<SeekerPostSummary> mine(
      @AuthenticationPrincipal LoginMember login,
      @RequestParam(required = false) SeekerPostStatus status,
      @Valid PageRequest page) {
    return seekerPostService.listMine(login.id(), status, page);
  }

  @PatchMapping("/api/seeker-posts/{id:\\d+}")
  SeekerPostDetail update(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @RequestBody SeekerPostUpdateRequest request) {
    request.validate();
    return seekerPostService.update(id, login.id(), request);
  }

  @PostMapping("/api/seeker-posts/{id:\\d+}/close")
  SeekerPostDetail close(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return seekerPostService.close(id, login.id());
  }

  private static Viewer viewer(LoginMember login) {
    return new Viewer(login.id(), "ADMIN".equals(login.memberType()));
  }
}
