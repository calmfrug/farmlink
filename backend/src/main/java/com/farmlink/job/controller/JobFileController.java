package com.farmlink.job.controller;

import com.farmlink.common.security.LoginMember;
import com.farmlink.job.dto.JobFileContent;
import com.farmlink.job.service.JobService;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JobFileController {

  private final JobService jobService;

  public JobFileController(JobService jobService) {
    this.jobService = jobService;
  }

  @GetMapping("/api/files/{fileId:\\d+}")
  ResponseEntity<Resource> get(
      @PathVariable Long fileId, @AuthenticationPrincipal LoginMember login) {
    JobFileContent file =
        login == null
            ? jobService.openFile(fileId, null, false)
            : jobService.openFile(fileId, login.id(), "ADMIN".equals(login.memberType()));
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(file.contentType()))
        .body(file.resource());
  }
}
