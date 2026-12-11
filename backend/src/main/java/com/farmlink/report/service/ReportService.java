package com.farmlink.report.service;

import com.farmlink.application.dto.ApplicationParties;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.report.domain.Report;
import com.farmlink.report.domain.ReportRow;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.dto.ReportAdminDetail;
import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.dto.ReportInputRules;
import com.farmlink.report.dto.ReportItem;
import com.farmlink.report.dto.ReportSearchRequest;
import com.farmlink.report.dto.ReportTarget;
import com.farmlink.report.mapper.BlockMapper;
import com.farmlink.report.mapper.ReportMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReportService {

  private static final String REPORT_REASON = "REPORT_REASON";

  private final ReportMapper mapper;
  private final BlockMapper blockMapper;
  private final CommonCodeService commonCodeService;
  private final ApplicationService applicationService;
  private final JobService jobService;
  private final MemberService memberService;
  private final Clock clock;
  private final ApplicationEventPublisher events;

  public ReportService(
      ReportMapper mapper,
      BlockMapper blockMapper,
      CommonCodeService commonCodeService,
      ApplicationService applicationService,
      JobService jobService,
      MemberService memberService,
      Clock clock,
      ApplicationEventPublisher events) {
    this.mapper = mapper;
    this.blockMapper = blockMapper;
    this.commonCodeService = commonCodeService;
    this.applicationService = applicationService;
    this.jobService = jobService;
    this.memberService = memberService;
    this.clock = clock;
    this.events = events;
  }

  @Transactional
  public ReportItem create(Long reporterId, ReportCreateRequest request) {
    commonCodeService.requireActive(REPORT_REASON, request.reasonType(), "reasonType");
    Long targetId = request.targetId();
    requireReportable(reporterId, targetId, mapper.findMemberType(targetId));
    ApplicationParties peeked =
        request.applicationId() == null ? null : peekParties(request.applicationId());
    if (request.jobPostId() != null && !mapper.existsJobPost(request.jobPostId())) {
      throw invalid("jobPostId");
    }
    if (peeked != null
        && request.jobPostId() != null
        && !peeked.jobPostId().equals(request.jobPostId())) {
      throw invalid("applicationId");
    }
    Long jobId = peeked != null ? peeked.jobPostId() : request.jobPostId();
    JobPost job = jobId == null ? null : lockJob(jobId);
    List<MemberLock> locks = memberService.lockForShare(List.of(reporterId, targetId), reporterId);
    requireReportable(reporterId, targetId, typeOf(targetId, locks));
    if (request.applicationId() != null) {
      ApplicationParties parties = applicationService.getParties(request.applicationId());
      requirePair(parties.posterId(), parties.workerId(), reporterId, targetId);
    } else if (job != null) {
      requireJobDealing(job, reporterId, targetId);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    Report report =
        Report.receive(
            reporterId,
            targetId,
            jobId,
            request.applicationId(),
            request.reasonType(),
            request.content(),
            now);
    try {
      mapper.insert(report);
    } catch (DuplicateKeyException e) {
      throw new BusinessException(ErrorCode.DUPLICATE);
    }
    return toItem(mapper.findRowById(report.getId()));
  }

  @Transactional(readOnly = true)
  public PageResponse<ReportItem> listMine(Long reporterId, PageRequest page) {
    List<ReportItem> content =
        mapper.findRowsByReporter(reporterId, page.size(), page.offset()).stream()
            .map(this::toItem)
            .toList();
    return PageResponse.of(content, page, mapper.countByReporter(reporterId));
  }

  @Transactional(readOnly = true)
  public PageResponse<ReportItem> search(ReportSearchRequest request, PageRequest page) {
    return PageResponse.of(List.of(), page, 0);
  }

  @Transactional(readOnly = true)
  public ReportAdminDetail get(Long reportId) {
    return emptyDetail(reportId);
  }

  @Transactional
  public ReportAdminDetail accept(Long reportId, ProcessRequest request, Long adminId) {
    return emptyDetail(reportId);
  }

  @Transactional
  public ReportAdminDetail dismiss(Long reportId, ProcessRequest request, Long adminId) {
    return emptyDetail(reportId);
  }

  private static ReportAdminDetail emptyDetail(Long reportId) {
    return new ReportAdminDetail(
        reportId, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, List.of(), List.of());
  }

  private ApplicationParties peekParties(Long applicationId) {
    try {
      return applicationService.peekParties(applicationId);
    } catch (BusinessException e) {
      if (e.errorCode() == ErrorCode.NOT_FOUND) {
        throw invalid("applicationId");
      }
      throw e;
    }
  }

  private JobPost lockJob(Long jobId) {
    try {
      return jobService.lockForShare(jobId);
    } catch (BusinessException e) {
      if (e.errorCode() == ErrorCode.NOT_FOUND) {
        throw invalid("jobPostId");
      }
      throw e;
    }
  }

  private void requireJobDealing(JobPost job, Long reporterId, Long targetId) {
    Long posterId = job.getPosterId();
    Long otherId;
    if (posterId.equals(reporterId)) {
      otherId = targetId;
    } else if (posterId.equals(targetId)) {
      otherId = reporterId;
    } else {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    if (!mapper.existsApplicationOf(job.getId(), otherId)) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
  }

  private static void requirePair(Long posterId, Long workerId, Long reporterId, Long targetId) {
    boolean pair =
        (posterId.equals(reporterId) && workerId.equals(targetId))
            || (posterId.equals(targetId) && workerId.equals(reporterId));
    if (!pair) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
  }

  private static void requireReportable(Long reporterId, Long targetId, MemberType targetType) {
    if (targetType == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (targetId.equals(reporterId) || targetType == MemberType.ADMIN) {
      throw invalid("targetId");
    }
  }

  private static MemberType typeOf(Long memberId, List<MemberLock> locks) {
    return locks.stream()
        .filter(lock -> lock.id().equals(memberId))
        .map(MemberLock::memberType)
        .findFirst()
        .orElse(null);
  }

  private static BusinessException invalid(String field) {
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError(field, ReportInputRules.UNSELECTABLE_MESSAGE)));
  }

  private ReportItem toItem(ReportRow row) {
    String targetName =
        row.targetStatus() == MemberStatus.WITHDRAWN ? Member.WITHDRAWN_NAME : row.targetName();
    return new ReportItem(
        row.id(),
        new ReportTarget(row.targetId(), targetName),
        row.reasonType(),
        commonCodeService.findNameIncludingInactive(REPORT_REASON, row.reasonType()),
        row.content(),
        row.jobPostId(),
        row.jobTitle(),
        row.applicationId(),
        row.status(),
        row.adminComment(),
        toOffset(row.createdAt()),
        toOffset(row.processedAt()));
  }

  private static OffsetDateTime toOffset(LocalDateTime time) {
    return time == null ? null : time.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
