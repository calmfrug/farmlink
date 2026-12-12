package com.farmlink.job.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.job.dto.JobAnswerRequest;
import com.farmlink.job.dto.JobQuestionItem;
import com.farmlink.job.dto.JobQuestionRequest;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobQuestionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JobQuestionController {

  private final JobQuestionService questionService;

  public JobQuestionController(JobQuestionService questionService) {
    this.questionService = questionService;
  }

  @GetMapping("/api/jobs/{id:\\d+}/questions")
  PageResponse<JobQuestionItem> list(
      @PathVariable Long id, @AuthenticationPrincipal LoginMember login, @Valid PageRequest page) {
    Viewer viewer =
        login == null
            ? Viewer.anonymous()
            : new Viewer(login.id(), "ADMIN".equals(login.memberType()));
    return questionService.list(id, viewer, page);
  }

  @PostMapping("/api/jobs/{id:\\d+}/questions")
  @ResponseStatus(HttpStatus.CREATED)
  JobQuestionItem create(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody JobQuestionRequest request) {
    return questionService.create(id, login.id(), request);
  }

  @DeleteMapping("/api/jobs/{id:\\d+}/questions/{questionId:\\d+}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(
      @PathVariable Long id,
      @PathVariable Long questionId,
      @AuthenticationPrincipal LoginMember login) {
    questionService.delete(id, questionId, login.id());
  }

  @PutMapping("/api/jobs/{id:\\d+}/questions/{questionId:\\d+}/answer")
  JobQuestionItem answer(
      @PathVariable Long id,
      @PathVariable Long questionId,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody JobAnswerRequest request) {
    return questionService.answer(id, questionId, login.id(), request);
  }
}
