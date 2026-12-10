package com.farmlink.report.service;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.dto.ReportItem;
import com.farmlink.report.mapper.ReportMapper;
import java.time.Clock;
import org.springframework.stereotype.Service;

@Service
public class ReportService {

  private final ReportMapper mapper;
  private final CommonCodeService commonCodeService;
  private final ApplicationService applicationService;
  private final JobService jobService;
  private final MemberService memberService;
  private final Clock clock;

  public ReportService(
      ReportMapper mapper,
      CommonCodeService commonCodeService,
      ApplicationService applicationService,
      JobService jobService,
      MemberService memberService,
      Clock clock) {
    this.mapper = mapper;
    this.commonCodeService = commonCodeService;
    this.applicationService = applicationService;
    this.jobService = jobService;
    this.memberService = memberService;
    this.clock = clock;
  }

  public ReportItem create(Long reporterId, ReportCreateRequest request) {
    throw new UnsupportedOperationException();
  }

  public PageResponse<ReportItem> listMine(Long reporterId, PageRequest page) {
    throw new UnsupportedOperationException();
  }
}
