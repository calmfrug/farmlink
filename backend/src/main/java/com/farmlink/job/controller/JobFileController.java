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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

@RestController
public class JobFileController {

  private static final String FILE_CACHE = "private, no-cache";
  private static final String THUMBNAIL_CACHE = "private, max-age=300";
  private static final String PROXY_DELIVERY = "X-Photo-Accel";
  private static final String ACCEL_REDIRECT = "X-Accel-Redirect";
  private static final String PROXY_PHOTO_PATH = "/internal/photos/";

  private final JobService jobService;

  public JobFileController(JobService jobService) {
    this.jobService = jobService;
  }

  @GetMapping("/api/files/{fileId:\\d+}")
  ResponseEntity<Resource> get(
      @PathVariable Long fileId, @AuthenticationPrincipal LoginMember login, WebRequest request) {
    return response(
        jobService.openFile(fileId, viewerId(login), isAdmin(login)), FILE_CACHE, request);
  }

  @GetMapping("/api/files/{fileId:\\d+}/thumbnail")
  ResponseEntity<Resource> getThumbnail(
      @PathVariable Long fileId, @AuthenticationPrincipal LoginMember login, WebRequest request) {
    return response(
        jobService.openThumbnail(fileId, viewerId(login), isAdmin(login)),
        THUMBNAIL_CACHE,
        request);
  }

  private static Long viewerId(LoginMember login) {
    return login == null ? null : login.id();
  }

  private static boolean isAdmin(LoginMember login) {
    return login != null && "ADMIN".equals(login.memberType());
  }

  private static ResponseEntity<Resource> response(
      JobFileContent file, String cacheControl, WebRequest request) {
    if (request.checkNotModified(file.etag())) {
      close(file.resource());
      return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
          .header(HttpHeaders.CACHE_CONTROL, cacheControl)
          .build();
    }
    ResponseEntity.BodyBuilder ok =
        ResponseEntity.ok()
            .header(HttpHeaders.CACHE_CONTROL, cacheControl)
            .contentType(MediaType.parseMediaType(file.contentType()));
    if ("on".equals(request.getHeader(PROXY_DELIVERY))) {
      close(file.resource());
      return ok.header(ACCEL_REDIRECT, PROXY_PHOTO_PATH + file.storedFileName()).build();
    }
    return ok.body(file.resource());
  }

  private static void close(Resource resource) {
    try {
      resource.getInputStream().close();
    } catch (IOException ignored) {
    }
  }
}
