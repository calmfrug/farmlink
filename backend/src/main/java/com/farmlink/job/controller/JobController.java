package com.farmlink.job.controller;

import com.farmlink.common.dto.CountedCursorPage;
import com.farmlink.common.dto.CursorRequest;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.dto.JobCancelRequest;
import com.farmlink.job.dto.JobCreateRequest;
import com.farmlink.job.dto.JobDateCount;
import com.farmlink.job.dto.JobDateCountRequest;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.dto.JobFileItem;
import com.farmlink.job.dto.JobInputRules;
import com.farmlink.job.dto.JobSearchRequest;
import com.farmlink.job.dto.JobSummary;
import com.farmlink.job.dto.JobUpdateRequest;
import com.farmlink.job.dto.MyOpenDates;
import com.farmlink.job.service.JobFileService;
import com.farmlink.job.service.JobService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class JobController {

  private final JobService jobService;
  private final JobFileService jobFileService;

  public JobController(JobService jobService, JobFileService jobFileService) {
    this.jobService = jobService;
    this.jobFileService = jobFileService;
  }

  @PostMapping("/api/jobs")
  @ResponseStatus(HttpStatus.CREATED)
  JobDetail create(
      @AuthenticationPrincipal LoginMember login,
      @RequestHeader(value = JobInputRules.REQUEST_KEY_HEADER, required = false) String requestKey,
      @Valid @RequestBody JobCreateRequest request) {
    return jobService.create(login.id(), request, requestKey);
  }

  @PostMapping("/api/jobs/{id:\\d+}/cancel")
  JobDetail cancel(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody JobCancelRequest request) {
    return jobService.cancel(id, login.id(), request);
  }

  @PatchMapping("/api/jobs/{id:\\d+}")
  JobDetail update(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @RequestBody JobUpdateRequest request) {
    request.validate();
    return jobService.update(id, login.id(), request);
  }

  @PostMapping(value = "/api/jobs/{id:\\d+}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  JobFileItem addFile(
      @PathVariable Long id,
      @RequestPart("file") MultipartFile file,
      @AuthenticationPrincipal LoginMember login) {
    return jobFileService.addFile(id, login.id(), file);
  }

  @DeleteMapping("/api/jobs/{id:\\d+}/files/{fileId:\\d+}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteFile(
      @PathVariable Long id,
      @PathVariable Long fileId,
      @AuthenticationPrincipal LoginMember login) {
    jobService.deleteFile(id, fileId, login.id());
  }

  @DeleteMapping("/api/jobs/{id:\\d+}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    jobService.delete(id, login.id());
  }

  @GetMapping("/api/jobs")
  CountedCursorPage<JobSummary> search(
      @AuthenticationPrincipal LoginMember login,
      @Valid JobSearchRequest request,
      @Valid CursorRequest page) {
    return jobService.search(request, login == null ? null : login.id(), page);
  }

  @GetMapping("/api/jobs/date-counts")
  List<JobDateCount> dateCounts(
      @AuthenticationPrincipal LoginMember login, @Valid JobDateCountRequest request) {
    return jobService.countByDate(request, login == null ? null : login.id());
  }

  @GetMapping("/api/jobs/{id:\\d+}")
  JobDetail get(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    if (login == null) {
      return jobService.get(id, null, false);
    }
    return jobService.get(id, login.id(), "ADMIN".equals(login.memberType()));
  }

  @GetMapping("/api/jobs/mine")
  PageResponse<JobSummary> mine(
      @AuthenticationPrincipal LoginMember login,
      @RequestParam(required = false) JobStatus status,
      @Valid PageRequest page) {
    return jobService.listMine(login.id(), status, page);
  }

  @GetMapping("/api/jobs/mine/open-dates")
  MyOpenDates myOpenDates(@AuthenticationPrincipal LoginMember login) {
    return jobService.findMyOpenDates(login.id());
  }
}
