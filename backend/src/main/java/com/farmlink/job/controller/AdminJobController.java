package com.farmlink.job.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.security.LoginMember;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.dto.JobSummary;
import com.farmlink.job.service.JobQuestionService;
import com.farmlink.job.service.JobService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminJobController {

  private final JobService jobService;
  private final JobQuestionService questionService;

  public AdminJobController(JobService jobService, JobQuestionService questionService) {
    this.jobService = jobService;
    this.questionService = questionService;
  }

  @GetMapping("/api/admin/jobs")
  PageResponse<JobSummary> list(
      @RequestParam(required = false) JobStatus status,
      @RequestParam(required = false) String keyword,
      @RequestParam(defaultValue = "false") boolean blinded,
      @Valid PageRequest page) {
    return jobService.listForAdmin(status, keyword, blinded, page);
  }

  @GetMapping("/api/admin/jobs/{id}")
  JobDetail get(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return jobService.get(id, login.id(), true);
  }

  @PostMapping("/api/admin/jobs/{id}/hide")
  JobDetail hide(
      @PathVariable Long id,
      @Valid @RequestBody ReasonRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return jobService.hide(id, request, login.id());
  }

  @PostMapping("/api/admin/jobs/{id}/unblind")
  JobDetail unblind(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return jobService.unblind(id, login.id());
  }

  @DeleteMapping("/api/admin/jobs/{id}/questions/{questionId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteQuestion(@PathVariable Long id, @PathVariable Long questionId) {
    questionService.deleteByAdmin(id, questionId);
  }
}
