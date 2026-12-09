package com.farmlink.application.controller;

import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.security.LoginMember;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ApplicationController {

  private final ApplicationService applicationService;

  public ApplicationController(ApplicationService applicationService) {
    this.applicationService = applicationService;
  }

  @PostMapping("/api/jobs/{id:\\d+}/applications")
  @ResponseStatus(HttpStatus.CREATED)
  ApplicationItem apply(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return applicationService.apply(id, login.id());
  }
}
