package com.farmlink.seeker.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.seeker.domain.OfferStatus;
import com.farmlink.seeker.dto.JobOfferItem;
import com.farmlink.seeker.dto.JobOfferRequest;
import com.farmlink.seeker.service.JobOfferService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JobOfferController {

  private final JobOfferService jobOfferService;

  public JobOfferController(JobOfferService jobOfferService) {
    this.jobOfferService = jobOfferService;
  }

  @PostMapping("/api/seeker-posts/{id:\\d+}/offers")
  @ResponseStatus(HttpStatus.CREATED)
  JobOfferItem offer(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody JobOfferRequest request) {
    return jobOfferService.offer(id, login.id(), request);
  }

  @GetMapping("/api/jobs/{id:\\d+}/offers")
  PageResponse<JobOfferItem> listByJob(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @RequestParam(required = false) OfferStatus status,
      @Valid PageRequest page) {
    return jobOfferService.listByJob(id, login.id(), status, page);
  }

  @GetMapping("/api/offers/received")
  PageResponse<JobOfferItem> listReceived(
      @AuthenticationPrincipal LoginMember login,
      @RequestParam(required = false) OfferStatus status,
      @Valid PageRequest page) {
    return jobOfferService.listReceived(login.id(), status, page);
  }

  @PostMapping("/api/offers/{id:\\d+}/cancel")
  JobOfferItem cancel(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return jobOfferService.cancel(id, login.id());
  }

  @PostMapping("/api/offers/{id:\\d+}/accept")
  JobOfferItem accept(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return jobOfferService.accept(id, login.id());
  }

  @PostMapping("/api/offers/{id:\\d+}/decline")
  JobOfferItem decline(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return jobOfferService.decline(id, login.id());
  }
}
