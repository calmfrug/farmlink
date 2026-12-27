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
import com.farmlink.common.privacy.PersonalDataMasker;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.report.domain.MemberBlock;
import com.farmlink.report.domain.MemberBlockedEvent;
import com.farmlink.report.domain.PastReportRow;
import com.farmlink.report.domain.Report;
import com.farmlink.report.domain.ReportAdminRow;
import com.farmlink.report.domain.ReportDealingRow;
import com.farmlink.report.domain.ReportLock;
import com.farmlink.report.domain.ReportRow;
import com.farmlink.report.domain.ReportStatus;
import com.farmlink.report.dto.PastReport;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.dto.ReportAdminDetail;
import com.farmlink.report.dto.ReportAdminSummary;
import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.dto.ReportDealing;
import com.farmlink.report.dto.ReportInputRules;
import com.farmlink.report.dto.ReportItem;
import com.farmlink.report.dto.ReportPartySummary;
import com.farmlink.report.dto.ReportSearchRequest;
import com.farmlink.report.dto.ReportTarget;
import com.farmlink.report.mapper.BlockMapper;
import com.farmlink.report.mapper.ReportMapper;
import com.farmlink.seeker.domain.SeekerPost;
import com.farmlink.seeker.domain.SeekerPostStatus;
import com.farmlink.seeker.service.SeekerPostService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
  private static final int POST_BLIND_REPORT_COUNT = 3;
  private static final int TRUSTED_REPORTER_MEMBER_DAYS = 7;

  private final ReportMapper mapper;
  private final BlockMapper blockMapper;
  private final CommonCodeService commonCodeService;
  private final ApplicationService applicationService;
  private final JobService jobService;
  private final SeekerPostService seekerPostService;
  private final MemberService memberService;
  private final Clock clock;
  private final ApplicationEventPublisher events;

  public ReportService(
      ReportMapper mapper,
      BlockMapper blockMapper,
      CommonCodeService commonCodeService,
      ApplicationService applicationService,
      JobService jobService,
      SeekerPostService seekerPostService,
      MemberService memberService,
      Clock clock,
      ApplicationEventPublisher events) {
    this.mapper = mapper;
    this.blockMapper = blockMapper;
    this.commonCodeService = commonCodeService;
    this.applicationService = applicationService;
    this.jobService = jobService;
    this.seekerPostService = seekerPostService;
    this.memberService = memberService;
    this.clock = clock;
    this.events = events;
  }

  @Transactional
  public ReportItem create(Long reporterId, ReportCreateRequest request) {
    commonCodeService.requireActive(REPORT_REASON, request.reasonType(), "reasonType");
    Long seekerPostId = request.seekerPostId();
    if (seekerPostId != null && (request.jobPostId() != null || request.applicationId() != null)) {
      throw invalid("seekerPostId");
    }
    Long targetId = request.targetId();
    requireReportable(reporterId, targetId, mapper.findMemberType(targetId));
    ApplicationParties peeked =
        request.applicationId() == null ? null : peekParties(request.applicationId());
    Long jobPosterId =
        request.jobPostId() == null ? null : mapper.findJobPosterId(request.jobPostId());
    if (request.jobPostId() != null && jobPosterId == null) {
      throw invalid("jobPostId");
    }
    if (seekerPostId != null) {
      Long authorId = mapper.findSeekerPostAuthorId(seekerPostId);
      if (authorId == null || !authorId.equals(targetId)) {
        throw invalid("seekerPostId");
      }
    }
    if (peeked != null
        && request.jobPostId() != null
        && !peeked.jobPostId().equals(request.jobPostId())) {
      throw invalid("applicationId");
    }
    Long jobId = peeked != null ? peeked.jobPostId() : request.jobPostId();
    boolean postReport = request.applicationId() == null && targetId.equals(jobPosterId);
    JobPost job = jobId == null ? null : lockJob(jobId, postReport);
    List<MemberLock> locks = memberService.lockForShare(List.of(reporterId, targetId), reporterId);
    requireReportable(reporterId, targetId, typeOf(targetId, locks));
    SeekerPost seekerPost = null;
    if (seekerPostId != null) {
      seekerPost = requireViewableSeekerPost(seekerPostId, reporterId, targetId, locks);
    } else if (request.applicationId() == null
        && job != null
        && job.getPosterId().equals(targetId)) {
      requireViewableJob(job.getId(), reporterId);
    }
    if (request.applicationId() != null) {
      ApplicationParties parties = applicationService.getParties(request.applicationId());
      requirePair(parties.posterId(), parties.workerId(), reporterId, targetId);
    } else if (job != null && !job.getPosterId().equals(targetId)) {
      requireJobDealing(job, reporterId, targetId);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    Report report =
        Report.receive(
            reporterId,
            targetId,
            jobId,
            request.applicationId(),
            seekerPostId,
            request.reasonType(),
            request.content(),
            now);
    try {
      mapper.insert(report);
    } catch (DuplicateKeyException e) {
      throw new BusinessException(ErrorCode.DUPLICATE);
    }
    LocalDateTime joinedBefore = now.minusDays(TRUSTED_REPORTER_MEMBER_DAYS);
    if (postReport
        && mapper.countBlindingPostReports(jobId, targetId, job.getBlindClearedAt(), joinedBefore)
            >= POST_BLIND_REPORT_COUNT) {
      jobService.blind(jobId, now);
    }
    if (seekerPost != null
        && mapper.countBlindingSeekerPostReports(
                seekerPostId, seekerPost.getBlindClearedAt(), joinedBefore)
            >= POST_BLIND_REPORT_COUNT) {
      seekerPostService.blind(seekerPostId, now);
    }
    return toMemberItem(mapper.findRowById(report.getId()));
  }

  @Transactional(readOnly = true)
  public PageResponse<ReportItem> listMine(Long reporterId, PageRequest page) {
    List<ReportItem> content =
        mapper.findRowsByReporter(reporterId, page.size(), page.offset()).stream()
            .map(ReportService::toMemberItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countByReporter(reporterId));
  }

  @Transactional(readOnly = true)
  public PageResponse<ReportItem> search(ReportSearchRequest request, PageRequest page) {
    LocalDateTime fromAt = request.from() == null ? null : request.from().atStartOfDay();
    LocalDateTime toAt =
        request.to() == null ? null : request.to().atTime(LocalTime.of(23, 59, 59));
    List<ReportItem> content =
        mapper.search(request, fromAt, toAt, page.size(), page.offset()).stream()
            .map(ReportService::toAdminItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countSearch(request, fromAt, toAt));
  }

  @Transactional(readOnly = true)
  public ReportAdminDetail get(Long reportId) {
    ReportAdminRow row = mapper.findAdminRowById(reportId);
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return toDetail(row);
  }

  @Transactional
  public ReportAdminDetail accept(Long reportId, ProcessRequest request, Long adminId) {
    ReportLock report = lockReceived(reportId);
    List<MemberLock> members = lockParties(report, adminId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    Long blockId =
        anyWithdrawn(members, report) ? null : block(report, request.comment(), adminId, now);
    mapper.process(reportId, ReportStatus.ACCEPTED, adminId, request.comment(), blockId, now);
    return toDetail(mapper.findAdminRowById(reportId));
  }

  @Transactional
  public ReportAdminDetail dismiss(Long reportId, ProcessRequest request, Long adminId) {
    ReportLock report = lockReceived(reportId);
    lockParties(report, adminId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    mapper.process(reportId, ReportStatus.DISMISSED, adminId, request.comment(), null, now);
    return toDetail(mapper.findAdminRowById(reportId));
  }

  private ReportLock lockReceived(Long reportId) {
    ReportLock report = mapper.findByIdForUpdate(reportId);
    if (report == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (report.status() != ReportStatus.RECEIVED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    return report;
  }

  private List<MemberLock> lockParties(ReportLock report, Long adminId) {
    return memberService.lockMixed(
        List.of(report.reporterId(), report.targetId()), List.of(adminId));
  }

  private static boolean anyWithdrawn(List<MemberLock> members, ReportLock report) {
    return members.stream()
        .filter(m -> m.id().equals(report.reporterId()) || m.id().equals(report.targetId()))
        .anyMatch(m -> m.status() == MemberStatus.WITHDRAWN);
  }

  private Long block(ReportLock report, String reason, Long adminId, LocalDateTime now) {
    MemberBlock block =
        MemberBlock.between(
            report.reporterId(), report.targetId(), report.id(), reason, adminId, now);
    try {
      blockMapper.insert(block);
    } catch (DuplicateKeyException e) {
      return blockMapper.findActiveIdForShare(block.getMemberLowId(), block.getMemberHighId());
    }
    events.publishEvent(new MemberBlockedEvent(block.getMemberLowId(), block.getMemberHighId()));
    return block.getId();
  }

  private ReportAdminDetail toDetail(ReportAdminRow row) {
    List<ReportDealing> dealings =
        mapper.findDealings(row.reporterId(), row.targetId()).stream()
            .map(ReportService::toDealing)
            .toList();
    List<PastReport> pastReports =
        mapper.findPastReports(row.id(), row.reporterId(), row.targetId()).stream()
            .map(ReportService::toPastReport)
            .toList();
    ReportAdminSummary admin =
        row.adminId() == null ? null : new ReportAdminSummary(row.adminId(), row.adminName());
    return new ReportAdminDetail(
        row.id(),
        party(row.reporterId(), row.reporterName(), row.reporterStatus(), row.reporterGradeCode()),
        party(row.targetId(), row.targetName(), row.targetStatus(), row.targetGradeCode()),
        row.reasonType(),
        commonCodeService.findNameIncludingInactive(REPORT_REASON, row.reasonType()),
        row.content(),
        row.jobPostId(),
        row.jobTitle(),
        row.applicationId(),
        row.seekerPostId(),
        row.seekerPostTitle(),
        row.postStatus(),
        row.postHiddenReason(),
        row.postLastWorkDate(),
        toOffset(row.postBlindedAt()),
        row.postOwnedByTarget(),
        row.status(),
        row.adminComment(),
        admin,
        row.blockId(),
        toOffset(row.createdAt()),
        toOffset(row.processedAt()),
        dealings,
        pastReports);
  }

  private static ReportPartySummary party(
      Long id, String name, MemberStatus status, String gradeCode) {
    return new ReportPartySummary(id, displayName(name, status), status, gradeCode);
  }

  private static ReportDealing toDealing(ReportDealingRow row) {
    return new ReportDealing(
        row.applicationId(),
        row.jobPostId(),
        row.jobTitle(),
        row.reporterRole(),
        row.status(),
        toOffset(row.appliedAt()),
        Math.toIntExact(row.noShowDays()));
  }

  private static PastReport toPastReport(PastReportRow row) {
    return new PastReport(
        row.id(),
        row.direction(),
        row.reasonType(),
        row.reasonName(),
        row.status(),
        toOffset(row.createdAt()));
  }

  private static String displayName(String name, MemberStatus status) {
    return status == MemberStatus.WITHDRAWN ? Member.WITHDRAWN_NAME : name;
  }

  private static String maskedName(String name, MemberStatus status) {
    return status == MemberStatus.WITHDRAWN
        ? Member.WITHDRAWN_NAME
        : PersonalDataMasker.maskName(name);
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

  private JobPost lockJob(Long jobId, boolean postReport) {
    try {
      return postReport ? jobService.lockForUpdate(jobId) : jobService.lockForShare(jobId);
    } catch (BusinessException e) {
      if (e.errorCode() == ErrorCode.NOT_FOUND) {
        throw invalid("jobPostId");
      }
      throw e;
    }
  }

  private void requireViewableJob(Long jobId, Long reporterId) {
    try {
      jobService.requireViewable(jobId, new Viewer(reporterId, false));
    } catch (BusinessException e) {
      if (e.errorCode() == ErrorCode.NOT_FOUND) {
        throw invalid("jobPostId");
      }
      throw e;
    }
  }

  private SeekerPost requireViewableSeekerPost(
      Long seekerPostId, Long reporterId, Long authorId, List<MemberLock> locks) {
    SeekerPost post = lockSeekerPost(seekerPostId);
    boolean blocked =
        blockMapper.existsActiveForShare(
            Math.min(reporterId, authorId), Math.max(reporterId, authorId));
    if (blocked
        || post.getStatus() != SeekerPostStatus.OPEN
        || post.getBlindedAt() != null
        || statusOf(authorId, locks) != MemberStatus.ACTIVE) {
      throw invalid("seekerPostId");
    }
    return post;
  }

  private SeekerPost lockSeekerPost(Long seekerPostId) {
    try {
      return seekerPostService.lockForUpdate(seekerPostId);
    } catch (BusinessException e) {
      if (e.errorCode() == ErrorCode.NOT_FOUND) {
        throw invalid("seekerPostId");
      }
      throw e;
    }
  }

  private static MemberStatus statusOf(Long memberId, List<MemberLock> locks) {
    return locks.stream()
        .filter(lock -> lock.id().equals(memberId))
        .map(MemberLock::status)
        .findFirst()
        .orElse(null);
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

  private static ReportItem toMemberItem(ReportRow row) {
    return toItem(row, maskedName(row.targetName(), row.targetStatus()));
  }

  private static ReportItem toAdminItem(ReportRow row) {
    return toItem(row, displayName(row.targetName(), row.targetStatus()));
  }

  private static ReportItem toItem(ReportRow row, String targetName) {
    return new ReportItem(
        row.id(),
        new ReportTarget(row.targetId(), targetName),
        row.reasonType(),
        row.reasonName(),
        row.content(),
        row.jobPostId(),
        row.jobTitle(),
        row.applicationId(),
        row.seekerPostId(),
        row.seekerPostTitle(),
        row.status(),
        row.adminComment(),
        toOffset(row.createdAt()),
        toOffset(row.processedAt()));
  }

  private static OffsetDateTime toOffset(LocalDateTime time) {
    return time == null ? null : time.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
