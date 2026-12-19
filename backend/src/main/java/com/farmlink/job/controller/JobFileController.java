package com.farmlink.job.controller;

import com.farmlink.common.security.LoginMember;
import com.farmlink.job.dto.JobFileContent;
import com.farmlink.job.service.JobService;
import java.io.IOException;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JobFileController {

  private static final String CACHE_CONTROL = "private, no-cache";

  private final JobService jobService;

  public JobFileController(JobService jobService) {
    this.jobService = jobService;
  }

  @GetMapping("/api/files/{fileId:\\d+}")
  ResponseEntity<Resource> get(
      @PathVariable Long fileId,
      @AuthenticationPrincipal LoginMember login,
      @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
    return response(jobService.openFile(fileId, viewerId(login), isAdmin(login)), ifNoneMatch);
  }

  @GetMapping("/api/files/{fileId:\\d+}/thumbnail")
  ResponseEntity<Resource> getThumbnail(
      @PathVariable Long fileId,
      @AuthenticationPrincipal LoginMember login,
      @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
    return response(jobService.openThumbnail(fileId, viewerId(login), isAdmin(login)), ifNoneMatch);
  }

  private static Long viewerId(LoginMember login) {
    return login == null ? null : login.id();
  }

  private static boolean isAdmin(LoginMember login) {
    return login != null && "ADMIN".equals(login.memberType());
  }

  private static ResponseEntity<Resource> response(JobFileContent file, String ifNoneMatch) {
    if (matches(file.etag(), ifNoneMatch)) {
      close(file.resource());
      return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
          .header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL)
          .header(HttpHeaders.ETAG, file.etag())
          .build();
    }
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL)
        .header(HttpHeaders.ETAG, file.etag())
        .contentType(MediaType.parseMediaType(file.contentType()))
        .body(file.resource());
  }

  private static boolean matches(String etag, String ifNoneMatch) {
    if (ifNoneMatch == null || ifNoneMatch.isBlank()) return false;
    for (String candidate : ifNoneMatch.split(",")) {
      String value = candidate.trim();
      if ("*".equals(value)) return true;
      if (value.startsWith("W/")) value = value.substring(2).trim();
      if (value.equals(etag)) return true;
    }
    return false;
  }

  private static void close(Resource resource) {
    try {
      resource.getInputStream().close();
    } catch (IOException ignored) {
    }
  }
}
