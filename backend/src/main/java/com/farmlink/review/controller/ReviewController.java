package com.farmlink.review.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.review.dto.ReviewItem;
import com.farmlink.review.dto.ReviewRequest;
import com.farmlink.review.service.ReviewService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReviewController {

  private final ReviewService reviewService;

  public ReviewController(ReviewService reviewService) {
    this.reviewService = reviewService;
  }

  @PostMapping("/api/applications/{id:\\d+}/reviews")
  @ResponseStatus(HttpStatus.CREATED)
  ReviewItem create(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody ReviewRequest request) {
    return reviewService.create(id, login.id(), request);
  }

  @GetMapping("/api/members/{id:\\d+}/reviews")
  PageResponse<ReviewItem> listReceived(@PathVariable Long id, @Valid PageRequest page) {
    return reviewService.listReceived(id, page);
  }
}
