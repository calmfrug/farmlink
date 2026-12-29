package com.farmlink.seeker.service;

import com.farmlink.application.dto.ApplicantHistory;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.block.NoMemberBlockPolicy;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.rating.RatingAverage;
import com.farmlink.common.sql.LockedRows;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.domain.JobOffer;
import com.farmlink.seeker.domain.JobOfferRow;
import com.farmlink.seeker.domain.OfferStatus;
import com.farmlink.seeker.domain.SeekerPost;
import com.farmlink.seeker.dto.JobOfferItem;
import com.farmlink.seeker.dto.JobOfferJob;
import com.farmlink.seeker.dto.JobOfferPoster;
import com.farmlink.seeker.dto.JobOfferRequest;
import com.farmlink.seeker.dto.SeekerPostInputRules;
import com.farmlink.seeker.dto.SeekerSummary;
import com.farmlink.seeker.mapper.JobOfferMapper;
import com.farmlink.seeker.mapper.SeekerPostMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobOfferService {

  private static final String OWN_POST = "내 구직 글에는 제안할 수 없어요.";
  private static final String NOT_ACCEPTING = "지금은 제안을 받지 않는 구직 글이에요.";
  private static final String BLOCKED = "차단 관계인 회원에게는 제안할 수 없어요.";
  private static final String SEEKER = "구직자";
  private static final String WORKER = "작업자";
  private static final String ALREADY_APPLIED = "이 %s가 이미 이 공고에 지원했어요. 지원자 관리에서 수락해 주세요.";
  private static final String ALREADY_OFFERED = "이 공고로 보낸 제안이 아직 응답을 기다리고 있어요.";
  private static final String NO_REOFFER = "이 공고로는 이 %s에게 다시 제안할 수 없어요.";
  private static final String WORKER_NOT_ACTIVE = "지금은 제안을 받을 수 없는 작업자예요.";
  private static final String OFFER_DAILY_LIMIT = "이 공고로는 이 %s에게 오늘 더 제안할 수 없어요. 내일 다시 제안해 주세요.";
  private static final String TOO_MANY = "응답을 기다리는 제안이 많아 더 보낼 수 없어요. 지난 제안을 정리해 주세요.";

  private record OfferGate(
      JobPost job, List<LocalDate> workDates, LocalDateTime now, List<MemberLock> locks) {}

  private final JobOfferMapper mapper;
  private final SeekerPostMapper seekerPostMapper;
  private final JobService jobService;
  private final MemberService memberService;
  private final ApplicationService applicationService;
  private final MemberBlockPolicy blockPolicy;
  private final NotificationService notificationService;
  private final Clock clock;

  public JobOfferService(
      JobOfferMapper mapper,
      SeekerPostMapper seekerPostMapper,
      JobService jobService,
      MemberService memberService,
      ApplicationService applicationService,
      ObjectProvider<MemberBlockPolicy> blockPolicy,
      NotificationService notificationService,
      Clock clock) {
    this.mapper = mapper;
    this.seekerPostMapper = seekerPostMapper;
    this.jobService = jobService;
    this.memberService = memberService;
    this.applicationService = applicationService;
    this.blockPolicy = blockPolicy.getIfAvailable(NoMemberBlockPolicy::new);
    this.notificationService = notificationService;
    this.clock = clock;
  }

  @Transactional
  public JobOfferItem offer(Long seekerPostId, Long posterId, JobOfferRequest request) {
    Long workerId = requireViewablePost(seekerPostId, posterId).getMemberId();
    OfferGate gate = prepareOffer(workerId, posterId, request);
    LocalDate today = gate.now().toLocalDate();
    SeekerPost post = seekerPostMapper.findByIdForShare(seekerPostId);
    if (workerId.equals(posterId)) {
      throw invalidState(OWN_POST);
    }
    if (!post.isInProgress(today)
        || post.getBlindedAt() != null
        || !isActive(gate.locks(), workerId)) {
      throw invalidState(NOT_ACCEPTING);
    }
    return insertOffer(gate, seekerPostId, posterId, workerId, request, SEEKER);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public JobOfferItem offerWithoutSeekerPost(
      Long workerId, Long posterId, JobOfferRequest request) {
    OfferGate gate = prepareOffer(workerId, posterId, request);
    if (!isActive(gate.locks(), workerId)) {
      throw invalidState(WORKER_NOT_ACTIVE);
    }
    return insertOffer(gate, null, posterId, workerId, request, WORKER);
  }

  private OfferGate prepareOffer(Long workerId, Long posterId, JobOfferRequest request) {
    JobPost job = jobService.lockOwnedForUpdate(request.jobPostId(), posterId);
    List<LocalDate> workDates = jobService.requireWorkDatesOf(job.getId(), request.workDates());
    LocalDateTime now = now();
    List<MemberLock> locks = memberService.lockForShare(List.of(posterId, workerId), posterId);
    return new OfferGate(job, workDates, now, locks);
  }

  private JobOfferItem insertOffer(
      OfferGate gate,
      Long seekerPostId,
      Long posterId,
      Long workerId,
      JobOfferRequest request,
      String partyLabel) {
    LocalDate today = gate.now().toLocalDate();
    requireOfferable(gate.job(), gate.workDates(), today);
    if (blockPolicy.isBlocked(posterId, workerId)) {
      throw new BusinessException(ErrorCode.BLOCKED, BLOCKED);
    }
    requireNoDuplicateOrReoffer(gate.job().getId(), workerId, partyLabel);
    if (mapper.countToWorkerSince(gate.job().getId(), workerId, today.atStartOfDay())
        >= SeekerPostInputRules.OFFERS_PER_WORKER_DAY_MAX) {
      throw new BusinessException(ErrorCode.DAILY_LIMIT, OFFER_DAILY_LIMIT.formatted(partyLabel));
    }
    JobOffer offer =
        JobOffer.offer(
            gate.job().getId(),
            seekerPostId,
            posterId,
            workerId,
            blankToNull(request.message()),
            gate.now());
    mapper.insert(offer);
    mapper.insertDates(offer.getId(), gate.workDates());
    notificationService.notify(
        workerId, NotificationType.OFFER_RECEIVED, gate.job().getId(), null, gate.job().getTitle());
    return toItem(mapper.findRowById(offer.getId(), today), today, false);
  }

  @Transactional
  public JobOfferItem cancel(Long offerId, Long posterId) {
    JobOffer found = mapper.findById(offerId);
    if (found == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!found.getPosterId().equals(posterId)) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    JobPost job = jobService.lockForUpdate(found.getJobPostId());
    JobOffer offer = mapper.findByIdForUpdate(offerId);
    if (offer.getStatus() != OfferStatus.OFFERED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = now();
    LockedRows.requireOne(mapper.cancelByPoster(offerId, now));
    notificationService.notify(
        offer.getWorkerId(), NotificationType.OFFER_CANCELED, job.getId(), null, job.getTitle());
    return toItem(mapper.findRowById(offerId, now.toLocalDate()), now.toLocalDate(), false);
  }

  @Retryable(includes = DeadlockLoserDataAccessException.class, maxRetries = 1, delay = 50)
  @Transactional
  public JobOfferItem accept(Long offerId, Long workerId) {
    JobOffer found = findOwnOffer(offerId, workerId);
    JobPost job = jobService.lockForUpdate(found.getJobPostId());
    LocalDateTime now = now();
    memberService.lockForShare(List.of(found.getPosterId(), workerId), workerId);
    if (mapper.findById(offerId).getStatus() != OfferStatus.OFFERED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    Long applicationId =
        applicationService.acceptOffered(job, workerId, mapper.findWorkDates(offerId), now);
    if (mapper.acceptByWorker(offerId, applicationId, now) == 0) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    notificationService.notify(
        found.getPosterId(),
        NotificationType.OFFER_ACCEPTED,
        job.getId(),
        applicationId,
        job.getTitle());
    return toItem(mapper.findRowById(offerId, now.toLocalDate()), now.toLocalDate(), true);
  }

  @Transactional
  public JobOfferItem decline(Long offerId, Long workerId) {
    JobOffer found = findOwnOffer(offerId, workerId);
    JobPost job = jobService.lockForUpdate(found.getJobPostId());
    if (mapper.findByIdForUpdate(offerId).getStatus() != OfferStatus.OFFERED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = now();
    LockedRows.requireOne(mapper.declineByWorker(offerId, now));
    notificationService.notify(
        found.getPosterId(), NotificationType.OFFER_DECLINED, job.getId(), null, job.getTitle());
    return toItem(mapper.findRowById(offerId, now.toLocalDate()), now.toLocalDate(), true);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void clearMessagesOf(Long posterId) {
    for (Long offerId : mapper.findIdsByPoster(posterId)) {
      mapper.clearMessage(offerId);
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelOfferedByMember(Long memberId) {
    Set<Long> targetIds = new TreeSet<>(mapper.findOfferedIdsOfWorker(memberId));
    targetIds.addAll(mapper.findOfferedIdsOfPoster(memberId));
    return cancelOfferedInIdOrder(targetIds);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelOfferedOfWorker(Long memberId) {
    return cancelOfferedInIdOrder(new TreeSet<>(mapper.findOfferedIdsOfWorker(memberId)));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelOfferedBetween(Long memberLowId, Long memberHighId) {
    Set<Long> targetIds = new TreeSet<>(mapper.findOfferedIdsBetween(memberLowId, memberHighId));
    targetIds.addAll(mapper.findOfferedIdsBetween(memberHighId, memberLowId));
    return cancelOfferedInIdOrder(targetIds);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelOfferedByJob(Long jobId) {
    return cancelOfferedInIdOrder(new TreeSet<>(mapper.findOfferedIdsOfJobs(List.of(jobId))));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelOfferedOfStartedJobs(List<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return 0;
    }
    return cancelOfferedInIdOrder(new TreeSet<>(mapper.findOfferedIdsOfJobs(jobIds)));
  }

  private int cancelOfferedInIdOrder(Set<Long> targetIds) {
    LocalDateTime now = now();
    if (targetIds.isEmpty()) {
      return 0;
    }
    List<Long> canceledIds = new ArrayList<>();
    for (JobOffer offer : mapper.findByIdsForUpdate(List.copyOf(targetIds))) {
      if (offer.getStatus() == OfferStatus.OFFERED) {
        canceledIds.add(offer.getId());
      }
    }
    if (!canceledIds.isEmpty()) {
      int updated = mapper.cancelBySystemLocked(canceledIds, now);
      LockedRows.requireAll(canceledIds, updated);
    }
    return canceledIds.size();
  }

  private JobOffer findOwnOffer(Long offerId, Long workerId) {
    JobOffer found = mapper.findById(offerId);
    if (found == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!found.getWorkerId().equals(workerId)) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    return found;
  }

  @Transactional(readOnly = true)
  public PageResponse<JobOfferItem> listByJob(
      Long jobId, Long posterId, OfferStatus status, PageRequest page) {
    JobView job = jobService.requireViewable(jobId, new Viewer(posterId, false));
    if (!posterId.equals(job.posterId())) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    LocalDate today = LocalDate.now(clock);
    return PageResponse.of(
        toItems(
            mapper.findByJobRows(jobId, status, today, page.size(), page.offset()), today, false),
        page,
        () -> mapper.countByJob(jobId, status));
  }

  @Transactional(readOnly = true)
  public PageResponse<JobOfferItem> listReceived(
      Long workerId, OfferStatus status, PageRequest page) {
    LocalDate today = LocalDate.now(clock);
    return PageResponse.of(
        toItems(
            mapper.findReceivedRows(workerId, status, today, page.size(), page.offset()),
            today,
            true),
        page,
        () -> mapper.countReceived(workerId, status));
  }

  private SeekerPost requireViewablePost(Long seekerPostId, Long viewerId) {
    SeekerPost post = seekerPostMapper.findById(seekerPostId);
    boolean viewable =
        post != null
            && (post.getMemberId().equals(viewerId)
                || seekerPostMapper.isVisibleTo(seekerPostId, viewerId));
    if (!viewable) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return post;
  }

  private static boolean isActive(List<MemberLock> locks, Long memberId) {
    return locks.stream()
        .anyMatch(lock -> lock.id().equals(memberId) && lock.status() == MemberStatus.ACTIVE);
  }

  private void requireOfferable(JobPost job, List<LocalDate> workDates, LocalDate today) {
    boolean recruiting = job.getStatus() == JobStatus.OPEN || job.getStatus() == JobStatus.CLOSED;
    if (!recruiting || job.getBlindedAt() != null) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (!today.isBefore(job.getFirstWorkDate())) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (!jobService.findFullDates(job, workDates).isEmpty()) {
      throw new BusinessException(ErrorCode.HEADCOUNT_FULL);
    }
    if (job.getStatus() == JobStatus.CLOSED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }

  private void requireNoDuplicateOrReoffer(Long jobId, Long workerId, String partyLabel) {
    ApplicantHistory history = applicationService.findHistory(jobId, workerId);
    if (history.active()) {
      throw new BusinessException(ErrorCode.DUPLICATE, ALREADY_APPLIED.formatted(partyLabel));
    }
    if (mapper.existsOffered(jobId, workerId)) {
      throw new BusinessException(ErrorCode.DUPLICATE, ALREADY_OFFERED);
    }
    if (history.rejected() || mapper.existsDeclined(jobId, workerId)) {
      throw invalidState(NO_REOFFER.formatted(partyLabel));
    }
    if (mapper.countOffered(jobId) >= SeekerPostInputRules.OFFERS_PER_JOB_MAX) {
      throw invalidState(TOO_MANY);
    }
  }

  private List<JobOfferItem> toItems(
      List<JobOfferRow> rows, LocalDate today, boolean viewerIsWorker) {
    return rows.stream().map(row -> toItem(row, today, viewerIsWorker)).toList();
  }

  private JobOfferItem toItem(JobOfferRow row, LocalDate today, boolean viewerIsWorker) {
    Double avgRating = RatingAverage.of(row.partyRatingSum(), row.partyReviewCount());
    JobOfferJob job =
        new JobOfferJob(
            row.jobId(),
            row.jobTitle(),
            row.jobStatus(),
            row.regionCode(),
            row.regionName(),
            row.firstWorkDate(),
            row.lastWorkDate(),
            workDates(row.workDates()),
            row.dailyWage(),
            row.hourlyWage(),
            row.startTime(),
            row.endTime(),
            row.restMinutes(),
            row.remainingHeadcount());
    JobOfferPoster poster =
        viewerIsWorker
            ? new JobOfferPoster(
                row.partyId(),
                row.partyName(),
                row.partyGradeCode(),
                avgRating,
                row.partyCompletedCount())
            : null;
    SeekerSummary worker =
        viewerIsWorker
            ? null
            : new SeekerSummary(
                row.partyId(),
                row.partyName(),
                row.partyGradeCode(),
                avgRating,
                row.partyCompletedCount(),
                row.partyNoShowCount90d());
    boolean acceptable =
        viewerIsWorker
            && row.status() == OfferStatus.OFFERED
            && row.jobStatus() == JobStatus.OPEN
            && today.isBefore(row.firstWorkDate())
            && row.fullOfferDateCount() == 0;
    return new JobOfferItem(
        row.id(),
        row.status(),
        row.canceledBy(),
        row.message(),
        toOffset(row.offeredAt()),
        toOffset(row.respondedAt()),
        toOffset(row.canceledAt()),
        row.seekerPostId(),
        row.applicationId(),
        workDates(row.offerDates()),
        job,
        poster,
        worker,
        acceptable);
  }

  private static List<LocalDate> workDates(String joined) {
    return Arrays.stream(joined.split(",")).map(LocalDate::parse).toList();
  }

  private static OffsetDateTime toOffset(LocalDateTime time) {
    return time == null ? null : time.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }

  private static String blankToNull(String message) {
    return message == null || message.isBlank() ? null : message;
  }

  private static BusinessException invalidState(String message) {
    return new BusinessException(ErrorCode.INVALID_STATE, message);
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }
}
