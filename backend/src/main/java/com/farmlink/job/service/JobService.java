package com.farmlink.job.service;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.dto.JobCreateRequest;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.dto.JobInputRules;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobService {

  private final JobMapper mapper;
  private final MemberService memberService;
  private final CommonCodeService commonCodeService;
  private final JobDetailConverter converter;
  private final Clock clock;

  public JobService(
      JobMapper mapper,
      MemberService memberService,
      CommonCodeService commonCodeService,
      JobDetailConverter converter,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.commonCodeService = commonCodeService;
    this.converter = converter;
    this.clock = clock;
  }

  @Transactional
  public JobDetail create(Long posterId, JobCreateRequest request) {
    List<LocalDate> workDates = validWorkDates(request.workDates());
    commonCodeService.requireActive("REGION", request.regionCode(), "regionCode");
    commonCodeService.requireActive("CROP", request.cropCode(), "cropCode");
    commonCodeService.requireActive("WORK_TYPE", request.workTypeCode(), "workTypeCode");
    requireActivePoster(posterId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    JobPost post =
        JobPost.create(
            posterId,
            request.title(),
            request.regionCode(),
            request.cropCode(),
            request.workTypeCode(),
            request.address(),
            request.startTime(),
            request.endTime(),
            request.headcount(),
            request.dailyWage(),
            request.description(),
            workDates.get(0),
            workDates.get(workDates.size() - 1),
            now);
    mapper.insert(post);
    mapper.insertWorkDates(post.getId(), workDates);
    return converter.toPosterView(mapper.findDetailRow(post.getId()), workDates);
  }

  private void requireActivePoster(Long posterId) {
    MemberLock poster =
        memberService.lockForShare(List.of(posterId)).stream()
            .findFirst()
            .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_STATE));
    if (poster.status() != MemberStatus.ACTIVE) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }

  private List<LocalDate> validWorkDates(List<LocalDate> requested) {
    List<LocalDate> dates = requested == null ? List.of() : requested;
    LocalDate today = LocalDate.now(clock);
    LocalDate last = today.plusDays(JobInputRules.WORK_DATES_WINDOW_DAYS);
    if (dates.stream().anyMatch(d -> !d.isAfter(today) || d.isAfter(last))) {
      throw invalidWorkDates(JobInputRules.WORK_DATES_RANGE_MESSAGE);
    }
    if (dates.isEmpty()) {
      throw invalidWorkDates(JobInputRules.WORK_DATES_EMPTY_MESSAGE);
    }
    if (dates.size() > JobInputRules.WORK_DATES_MAX) {
      throw invalidWorkDates(JobInputRules.WORK_DATES_TOO_MANY_MESSAGE);
    }
    if (new HashSet<>(dates).size() != dates.size()) {
      throw invalidWorkDates(JobInputRules.WORK_DATES_DUPLICATE_MESSAGE);
    }
    return dates.stream().sorted().toList();
  }

  private static BusinessException invalidWorkDates(String message) {
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError("workDates", message)));
  }
}
