package com.farmlink.job.controller;

import com.farmlink.common.security.LoginMember;
import com.farmlink.job.dto.JobCreateRequest;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.service.JobService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JobController {

  private final JobService jobService;

  public JobController(JobService jobService) {
    this.jobService = jobService;
  }

  @PostMapping("/api/jobs")
  @ResponseStatus(HttpStatus.CREATED)
  JobDetail create(
      @AuthenticationPrincipal LoginMember login, @Valid @RequestBody JobCreateRequest request) {
    return jobService.create(login.id(), request);
  }
}
