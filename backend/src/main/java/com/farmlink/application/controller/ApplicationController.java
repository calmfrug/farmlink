package com.farmlink.application.controller;

import com.farmlink.application.domain.ApplicantSort;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.dto.ApplicationCancelRequest;
import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.dto.ApplicationRejectRequest;
import com.farmlink.application.dto.ApplyRequest;
import com.farmlink.application.dto.AttendanceRequest;
import com.farmlink.application.dto.AttendanceResult;
import com.farmlink.application.dto.CheckInRequest;
import com.farmlink.application.dto.CheckInResult;
import com.farmlink.application.dto.DisputeRequest;
import com.farmlink.application.dto.ScheduleItem;
import com.farmlink.application.dto.TodayWork;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.common.security.LoginMember;
import com.farmlink.common.validation.InDateRange;
import com.farmlink.job.dto.JobInputRules;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ApplicationController {

  private static final String CODE_MISMATCH_MESSAGE = "현장 확인 코드가 맞지 않습니다.";

  private final ApplicationService applicationService;

  public ApplicationController(ApplicationService applicationService) {
    this.applicationService = applicationService;
  }

  @PostMapping("/api/jobs/{id:\\d+}/applications")
  @ResponseStatus(HttpStatus.CREATED)
  ApplicationItem apply(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody(required = false) ApplyRequest request) {
    if (request == null) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT,
          ErrorCode.INVALID_INPUT.message(),
          List.of(new FieldError("workDates", JobInputRules.REQUIRED)));
    }
    return applicationService.apply(id, login.id(), request);
  }

  @GetMapping("/api/jobs/{id:\\d+}/applications")
  PageResponse<ApplicationItem> listByJob(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @RequestParam(required = false) ApplicationStatus status,
      @RequestParam(required = false) @InDateRange LocalDate workDate,
      @RequestParam(defaultValue = "appliedAt") ApplicantSort sort,
      @Valid PageRequest page) {
    return applicationService.listByJob(id, login.id(), status, workDate, sort, page);
  }

  @GetMapping("/api/applications/mine")
  PageResponse<ApplicationItem> listMine(
      @AuthenticationPrincipal LoginMember login,
      @RequestParam(required = false) ApplicationStatus status,
      @Valid PageRequest page) {
    return applicationService.listMine(login.id(), status, page);
  }

  @GetMapping("/api/applications/mine/today")
  TodayWork getTodayWork(@AuthenticationPrincipal LoginMember login) {
    return applicationService.getTodayWork(login.id());
  }

  @GetMapping("/api/applications/{id:\\d+}")
  ApplicationItem get(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return applicationService.get(id, login.id());
  }

  @PostMapping("/api/applications/{id:\\d+}/cancel")
  ApplicationItem cancel(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody(required = false) ApplicationCancelRequest request) {
    return applicationService.cancel(id, login.id(), request == null ? null : request.reason());
  }

  @PostMapping("/api/applications/{id:\\d+}/cancel-remaining")
  ApplicationItem cancelRemaining(
      @PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return applicationService.cancelRemaining(id, login.id());
  }

  @PostMapping("/api/applications/{id:\\d+}/reject")
  ApplicationItem reject(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody(required = false) ApplicationRejectRequest request) {
    return applicationService.reject(id, login.id(), request == null ? null : request.reason());
  }

  @PostMapping("/api/applications/{id:\\d+}/accept")
  ApplicationItem accept(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return applicationService.accept(id, login.id());
  }

  @GetMapping("/api/applications/{id:\\d+}/schedules")
  List<ScheduleItem> schedules(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return applicationService.getSchedules(id, login.id());
  }

  @PatchMapping("/api/schedules/{id:\\d+}/attendance")
  AttendanceResult checkAttendance(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody AttendanceRequest request) {
    return applicationService.checkAttendance(id, login.id(), request);
  }

  @PostMapping("/api/schedules/{id:\\d+}/check-in")
  ScheduleItem checkIn(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody CheckInRequest request) {
    return switch (applicationService.checkIn(id, login.id(), request)) {
      case CheckInResult.CheckedIn checkedIn -> checkedIn.schedule();
      case CheckInResult.CodeMismatch mismatch ->
          throw new BusinessException(
              ErrorCode.INVALID_INPUT,
              CODE_MISMATCH_MESSAGE,
              List.of(new FieldError("code", CODE_MISMATCH_MESSAGE)));
    };
  }

  @PostMapping("/api/schedules/{id:\\d+}/dispute")
  ScheduleItem dispute(
      @PathVariable Long id,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody DisputeRequest request) {
    return applicationService.dispute(id, login.id(), request);
  }
}
