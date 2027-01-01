package com.farmlink.application.service;

import com.farmlink.application.domain.ApplicantSort;
import com.farmlink.application.domain.ApplicationDateRow;
import com.farmlink.application.domain.ApplicationPolicy;
import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.AttendanceNoticeTarget;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.CheckinType;
import com.farmlink.application.domain.DisputeOwner;
import com.farmlink.application.domain.DisputeRow;
import com.farmlink.application.domain.DisputeStatus;
import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.domain.NewDispute;
import com.farmlink.application.domain.NewSchedule;
import com.farmlink.application.domain.PendingSchedule;
import com.farmlink.application.domain.ScheduleDisputeRow;
import com.farmlink.application.domain.ScheduleOwner;
import com.farmlink.application.domain.WaitingApplication;
import com.farmlink.application.domain.WorkSchedule;
import com.farmlink.application.dto.ApplicantHistory;
import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.dto.ApplicationParties;
import com.farmlink.application.dto.ApplyRequest;
import com.farmlink.application.dto.AttendanceChoice;
import com.farmlink.application.dto.AttendanceDisputeAdminDetail;
import com.farmlink.application.dto.AttendanceDisputeItem;
import com.farmlink.application.dto.AttendanceRequest;
import com.farmlink.application.dto.AttendanceResult;
import com.farmlink.application.dto.CheckInRequest;
import com.farmlink.application.dto.CheckInResult;
import com.farmlink.application.dto.DisputeJobRef;
import com.farmlink.application.dto.DisputeMemberRef;
import com.farmlink.application.dto.DisputeRequest;
import com.farmlink.application.dto.FinishResult;
import com.farmlink.application.dto.ScheduleDispute;
import com.farmlink.application.dto.ScheduleItem;
import com.farmlink.application.dto.TodayWork;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.block.NoMemberBlockPolicy;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.sql.LockedRows;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Service
public class ApplicationService {
  private static final Logger log = LoggerFactory.getLogger(ApplicationService.class);
  static final String BEFORE_WORK_DATE_REASON = "작업일 당일부터 출근을 처리할 수 있습니다.";
  static final String BEFORE_START_TIME_REASON = "근무 시작 시각부터 노쇼로 처리할 수 있습니다.";
  static final String PAST_NO_SHOW_DEADLINE_REASON = "마지막 작업일 3일 뒤까지만 노쇼로 처리할 수 있습니다.";
  static final String NOT_WORK_DATE_REASON = "근무 당일에만 출근을 신고할 수 있습니다.";
  static final String CHECKIN_LIMIT_REASON = "코드 입력 횟수를 넘었습니다. 코드 없이 출근을 신고하세요.";
  static final String CODE_CHECKED_REASON = "작업자가 현장 확인 코드로 출근을 신고한 근무입니다.";
  static final String DISPUTE_DEADLINE_PASSED_REASON = "이의 제기 기한이 지났습니다.";
  private static final String ALREADY_APPLIED = "이미 이 공고에 지원했어요. 지원을 취소한 뒤 제안을 수락해 주세요.";
  private static final String APPLY_DAILY_LIMIT = "이 공고에는 오늘 더 지원할 수 없습니다. 내일 다시 지원하세요.";
  private static final int CHECKIN_FAIL_LIMIT = 5;
  private static final int ACCEPT_CANCEL_LIMIT = 3;
  private static final int ACCEPT_CANCEL_DAYS = 7;
  private static final int AUTO_ATTEND_AFTER_DAYS = 3;
  private static final int NOTICE_BEFORE_DAYS = 2;
  private static final int REMIND_BEFORE_DAYS = 2;
  private static final DateTimeFormatter WORK_DATE_FORMAT = DateTimeFormatter.ofPattern("M/d");

  private final ApplicationMapper mapper;
  private final JobService jobService;
  private final MemberService memberService;
  private final SettlementService settlementService;
  private final NotificationService notificationService;
  private final ApplicationBackfillService backfillService;
  private final MemberBlockPolicy blockPolicy;
  private final ApplicationItemConverter converter;
  private final TransactionOperations transaction;
  private final Clock clock;

  public ApplicationService(
      ApplicationMapper mapper,
      JobService jobService,
      MemberService memberService,
      SettlementService settlementService,
      NotificationService notificationService,
      ApplicationBackfillService backfillService,
      ObjectProvider<MemberBlockPolicy> blockPolicy,
      ApplicationItemConverter converter,
      TransactionOperations transaction,
      Clock clock) {
    this.mapper = mapper;
    this.jobService = jobService;
    this.memberService = memberService;
    this.settlementService = settlementService;
    this.notificationService = notificationService;
    this.backfillService = backfillService;
    this.blockPolicy = blockPolicy.getIfAvailable(NoMemberBlockPolicy::new);
    this.converter = converter;
    this.transaction = transaction;
    this.clock = clock;
  }

  @Retryable(includes = DeadlockLoserDataAccessException.class, maxRetries = 1, delay = 50)
  @Transactional
  public ApplicationItem apply(Long jobId, Long workerId, ApplyRequest request) {
    JobPost job = jobService.lockForUpdate(jobId);
    List<LocalDate> workDates =
        lockViewableApplicant(jobId, job.getPosterId(), workerId, request.workDates());
    if (workerId.equals(job.getPosterId())) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (job.getStatus() != JobStatus.OPEN) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (!now.toLocalDate().isBefore(job.getFirstWorkDate())) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (blockPolicy.isBlocked(workerId, job.getPosterId())) {
      throw new BusinessException(ErrorCode.BLOCKED);
    }
    if (mapper.existsActive(jobId, workerId)) {
      throw new BusinessException(ErrorCode.DUPLICATE);
    }
    if (mapper.existsRejected(jobId, workerId)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (mapper.countByApplicantSince(jobId, workerId, now.toLocalDate().atStartOfDay())
        >= ApplicationPolicy.APPLICATIONS_PER_JOB_DAY_MAX) {
      throw new BusinessException(ErrorCode.DAILY_LIMIT, APPLY_DAILY_LIMIT);
    }
    JobApplication application = JobApplication.apply(jobId, workerId, now);
    mapper.insert(application);
    mapper.insertDates(application.getId(), workDates);
    notificationService.notify(
        job.getPosterId(),
        NotificationType.APPLICATION_RECEIVED,
        jobId,
        application.getId(),
        job.getTitle());
    return converter.toWorkerItem(
        mapper.findRowById(application.getId(), today()), today(), workDates);
  }

  @Transactional(readOnly = true)
  public ApplicantHistory findHistory(Long jobId, Long workerId) {
    return new ApplicantHistory(
        mapper.existsActive(jobId, workerId), mapper.existsRejected(jobId, workerId));
  }

  @Transactional(readOnly = true)
  public ApplicationParties peekParties(Long applicationId) {
    return requireFound(mapper.findPartiesById(applicationId));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public ApplicationParties getParties(Long applicationId) {
    return requireFound(mapper.findPartiesByIdForShare(applicationId));
  }

  private static ApplicationParties requireFound(ApplicationParties parties) {
    if (parties == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return parties;
  }

  @Transactional(readOnly = true)
  public ApplicationItem get(Long applicationId, Long actorId) {
    ApplicationRow row = mapper.findRowById(applicationId, today());
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (actorId.equals(row.applicantId())) {
      return converter.toWorkerItem(row, today(), mapper.findWorkDates(applicationId));
    }
    if (actorId.equals(row.posterId())) {
      return converter.toPosterItem(row, today(), mapper.findWorkDates(applicationId));
    }
    throw notParty(row.jobId(), actorId);
  }

  @Retryable(includes = DeadlockLoserDataAccessException.class, maxRetries = 1, delay = 50)
  public ApplicationItem cancel(Long applicationId, Long actorId, String reason) {
    try {
      return transaction.execute(status -> cancel(applicationId, actorId, reason, false));
    } catch (BackfillShortException e) {
      log.info("앞쪽 대기자로 빈 날짜를 채우지 못해 대기자 전원을 잠가 다시 취소합니다. applicationId={}", applicationId);
      return transaction.execute(status -> cancel(applicationId, actorId, reason, true));
    }
  }

  private ApplicationItem cancel(
      Long applicationId, Long actorId, String reason, boolean allWaiting) {
    JobApplication found = mapper.findById(applicationId);
    if (found == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockForUpdate(found.getJobPostId());
    canceledBy(found, job, actorId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    List<LocalDate> freedDates = findFreedDates(applicationId, job, now.toLocalDate());
    List<WaitingApplication> waiting =
        freedDates.isEmpty() ? List.of() : backfillService.findWaiting(job.getId(), freedDates);
    List<WaitingApplication> ahead =
        allWaiting ? waiting : backfillService.findAhead(job, freedDates, waiting);
    List<Long> partyIds = List.of(found.getApplicantId(), job.getPosterId());
    JobApplication application;
    List<WaitingApplication> acceptable = List.of();
    if (ahead.isEmpty()) {
      memberService.lockForShare(partyIds);
      application = mapper.findByIdForUpdate(applicationId);
    } else {
      List<MemberLock> members =
          memberService.lockMixedInRuns(
              ahead.stream().map(WaitingApplication::applicantId).toList(), partyIds);
      Map<Long, JobApplication> applications = lockApplications(applicationId, ahead);
      application = applications.get(applicationId);
      acceptable = findAcceptable(ahead, members, applications);
    }
    CanceledBy canceledBy = canceledBy(application, job, actorId);
    if (application.getStatus() == ApplicationStatus.ACCEPTED) {
      if (now.toLocalDate().isAfter(job.getLastWorkDate())) {
        throw new BusinessException(ErrorCode.INVALID_STATE);
      }
      if (canceledBy == CanceledBy.POSTER
          && mapper.countAcceptCanceledByPosterSince(job.getId(), now.minusDays(ACCEPT_CANCEL_DAYS))
              >= ACCEPT_CANCEL_LIMIT) {
        throw new BusinessException(ErrorCode.ACCEPT_CANCEL_LIMIT);
      }
      cancelAccepted(application, job, canceledBy, reason, now);
      backfillService.acceptWaiting(
          job, freedDates, acceptable, ahead.size() < waiting.size(), now.toLocalDate(), now);
    } else if (application.getStatus() == ApplicationStatus.APPLIED) {
      LockedRows.requireOne(
          mapper.cancel(applicationId, ApplicationStatus.APPLIED, canceledBy, now, reason));
    } else {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    notifyCanceled(application, job, canceledBy);
    ApplicationRow row = mapper.findRowById(applicationId, today());
    List<LocalDate> workDates = mapper.findWorkDates(applicationId);
    return canceledBy == CanceledBy.APPLICANT
        ? converter.toWorkerItem(row, today(), workDates)
        : converter.toPosterItem(row, today(), workDates);
  }

  @Transactional
  public ApplicationItem cancelRemaining(Long applicationId, Long workerId) {
    JobApplication found = mapper.findById(applicationId);
    if (found == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockForUpdate(found.getJobPostId());
    if (canceledBy(found, job, workerId) != CanceledBy.APPLICANT) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    LocalDate today = today();
    memberService.lockForShare(List.of(workerId, job.getPosterId()), workerId);
    JobApplication application = mapper.findByIdForUpdate(applicationId);
    List<WorkSchedule> schedules = mapper.findSchedulesByApplication(applicationId);
    boolean awaitingPoster =
        findCancelBlock(schedules, CanceledBy.APPLICANT, today)
            .filter(code -> code == ErrorCode.ATTENDANCE_AWAITING_POSTER)
            .isPresent();
    List<WorkSchedule> remaining =
        schedules.stream().filter(schedule -> schedule.removableFrom(today)).toList();
    if (application.getStatus() != ApplicationStatus.ACCEPTED
        || !awaitingPoster
        || remaining.isEmpty()) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    List<Long> scheduleIds = remaining.stream().map(WorkSchedule::id).toList();
    List<LocalDate> dates = remaining.stream().map(WorkSchedule::workDate).toList();
    mapper.findPendingSchedulesForUpdate(scheduleIds);
    int deleted = mapper.deletePendingByIds(scheduleIds);
    LockedRows.requireAll(scheduleIds, deleted);
    int deletedDates = mapper.deleteDates(applicationId, dates);
    LockedRows.requireAll(dates, deletedDates);
    jobService.decreaseAccepted(job, dates, today);
    notificationService.notify(
        job.getPosterId(),
        NotificationType.REMAINING_DAYS_CANCELED,
        job.getId(),
        applicationId,
        job.getTitle());
    return converter.toWorkerItem(
        mapper.findRowById(applicationId, today), today, mapper.findWorkDates(applicationId));
  }

  private List<LocalDate> findFreedDates(Long applicationId, JobPost job, LocalDate today) {
    JobApplication current = mapper.findById(applicationId);
    if (current.getStatus() != ApplicationStatus.ACCEPTED
        || !today.isBefore(job.getFirstWorkDate())) {
      return List.of();
    }
    return jobService.findFullDates(job, mapper.findWorkDates(applicationId));
  }

  private Map<Long, JobApplication> lockApplications(
      Long applicationId, List<WaitingApplication> waiting) {
    Set<Long> ids = new TreeSet<>();
    ids.add(applicationId);
    waiting.forEach(candidate -> ids.add(candidate.id()));
    return mapper.findByIdsForUpdate(ids).stream()
        .collect(Collectors.toMap(JobApplication::getId, Function.identity()));
  }

  private static List<WaitingApplication> findAcceptable(
      List<WaitingApplication> waiting,
      List<MemberLock> lockedMembers,
      Map<Long, JobApplication> lockedApplications) {
    Set<Long> activeIds =
        lockedMembers.stream()
            .filter(member -> member.status() == MemberStatus.ACTIVE)
            .map(MemberLock::id)
            .collect(Collectors.toSet());
    return waiting.stream()
        .filter(candidate -> activeIds.contains(candidate.applicantId()))
        .filter(candidate ->
            lockedApplications.get(candidate.id()).getStatus() == ApplicationStatus.APPLIED)
        .toList();
  }

  private void notifyCanceled(JobApplication application, JobPost job, CanceledBy canceledBy) {
    boolean byWorker = canceledBy == CanceledBy.APPLICANT;
    notificationService.notify(
        byWorker ? job.getPosterId() : application.getApplicantId(),
        byWorker
            ? NotificationType.APPLICATION_CANCELED_BY_WORKER
            : NotificationType.APPLICATION_CANCELED_BY_POSTER,
        job.getId(),
        application.getId(),
        job.getTitle());
  }

  private void cancelAccepted(
      JobApplication application,
      JobPost job,
      CanceledBy canceledBy,
      String reason,
      LocalDateTime now) {
    LocalDate today = now.toLocalDate();
    Long applicationId = application.getId();
    Optional<ErrorCode> block =
        findCancelBlock(mapper.findSchedulesByApplication(applicationId), canceledBy, today);
    if (block.isPresent()) {
      throw new BusinessException(block.get());
    }
    settlePendingSchedules(List.of(applicationId), today, now);
    LockedRows.requireOne(
        mapper.cancel(applicationId, ApplicationStatus.ACCEPTED, canceledBy, now, reason));
    jobService.decreaseAccepted(job, mapper.findWorkDates(applicationId), today);
    if (mapper.countAttended(applicationId) >= 1) {
      settlementService.createFor(applicationId);
    }
  }

  private static Optional<ErrorCode> findCancelBlock(
      List<WorkSchedule> schedules, CanceledBy canceledBy, LocalDate today) {
    boolean disputed = schedules.stream().anyMatch(s -> s.attendance() == Attendance.DISPUTED);
    boolean byPoster = canceledBy == CanceledBy.POSTER;
    if (disputed || (byPoster && schedules.stream().anyMatch(s -> s.disputable(today)))) {
      return Optional.of(ErrorCode.INVALID_STATE);
    }
    if (byPoster && schedules.stream().anyMatch(s -> s.reportedUnchecked(today))) {
      return Optional.of(ErrorCode.ATTENDANCE_UNCHECKED);
    }
    if (!byPoster && schedules.stream().anyMatch(s -> s.awaitingPoster(today))) {
      return Optional.of(ErrorCode.ATTENDANCE_AWAITING_POSTER);
    }
    return Optional.empty();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void cancelAllByJob(
      Long jobId, LocalDateTime canceledAt, String reason, boolean keepBlocked) {
    JobPost job = jobService.lockForUpdate(jobId);
    List<JobApplication> unlocked = mapper.findActiveByJob(jobId);
    Set<Long> memberIds = new TreeSet<>();
    memberIds.add(job.getPosterId());
    unlocked.stream()
        .filter(a -> a.getStatus() == ApplicationStatus.ACCEPTED)
        .forEach(a -> memberIds.add(a.getApplicantId()));
    memberService.lockForShare(memberIds);
    List<JobApplication> locked = mapper.findActiveByJobForUpdate(jobId);
    List<Long> appliedIds = new ArrayList<>();
    List<Long> acceptedIds = new ArrayList<>();
    for (JobApplication application : locked) {
      if (application.getStatus() == ApplicationStatus.ACCEPTED) {
        acceptedIds.add(application.getId());
      } else {
        appliedIds.add(application.getId());
      }
    }
    if (!appliedIds.isEmpty()) {
      int updated = mapper.cancelLocked(appliedIds, CanceledBy.POSTER, canceledAt, reason);
      LockedRows.requireAll(appliedIds, updated);
    }
    Set<Long> keptIds = new HashSet<>();
    if (!acceptedIds.isEmpty()) {
      LocalDate today = canceledAt.toLocalDate();
      SortedMap<Long, ErrorCode> blocks = findPosterCancelBlocks(acceptedIds, today);
      if (!keepBlocked && !blocks.isEmpty()) {
        throw new BusinessException(blocks.get(blocks.firstKey()));
      }
      keptIds.addAll(blocks.keySet());
      List<Long> canceledIds = acceptedIds.stream().filter(id -> !keptIds.contains(id)).toList();
      if (!canceledIds.isEmpty()) {
        settlePendingSchedules(canceledIds, today, canceledAt);
        int updated =
            mapper.cancelAcceptedLocked(canceledIds, CanceledBy.POSTER, canceledAt, reason);
        LockedRows.requireAll(canceledIds, updated);
        jobService.decreaseAcceptedByDate(job, countByWorkDate(canceledIds), today);
        settlementService.createForAll(canceledIds);
      }
    }
    List<Long> workerIds =
        locked.stream()
            .filter(a -> !keptIds.contains(a.getId()))
            .map(JobApplication::getApplicantId)
            .toList();
    notificationService.notifyAll(workerIds, NotificationType.JOB_CANCELED, jobId, job.getTitle());
    List<Long> keptWorkerIds =
        locked.stream()
            .filter(a -> keptIds.contains(a.getId()))
            .map(JobApplication::getApplicantId)
            .toList();
    notificationService.notifyAll(
        keptWorkerIds, NotificationType.JOB_HIDDEN_TO_WORKER, jobId, job.getTitle());
  }

  private SortedMap<Long, ErrorCode> findPosterCancelBlocks(
      List<Long> applicationIds, LocalDate today) {
    SortedMap<Long, ErrorCode> blocks = new TreeMap<>();
    mapper.findSchedulesByApplications(applicationIds).stream()
        .collect(Collectors.groupingBy(WorkSchedule::applicationId))
        .forEach((applicationId, schedules) ->
            findCancelBlock(schedules, CanceledBy.POSTER, today)
                .ifPresent(code -> blocks.put(applicationId, code)));
    return blocks;
  }

  private void settlePendingSchedules(
      List<Long> applicationIds, LocalDate today, LocalDateTime now) {
    List<Long> pendingIds = mapper.findPendingScheduleIdsByApplications(applicationIds);
    if (pendingIds.isEmpty()) {
      return;
    }
    Map<Boolean, List<Long>> idsByAttended =
        mapper.findPendingSchedulesForUpdate(pendingIds).stream()
            .collect(
                Collectors.partitioningBy(
                    schedule -> schedule.attendedBefore(today),
                    Collectors.mapping(PendingSchedule::id, Collectors.toList())));
    List<Long> attendedIds = idsByAttended.get(true);
    if (!attendedIds.isEmpty()) {
      int updated = mapper.attendLocked(attendedIds, now);
      LockedRows.requireAll(attendedIds, updated);
    }
    List<Long> deletedIds = idsByAttended.get(false);
    if (!deletedIds.isEmpty()) {
      int deleted = mapper.deletePendingByIds(deletedIds);
      LockedRows.requireAll(deletedIds, deleted);
    }
  }

  private Map<LocalDate, Long> countByWorkDate(List<Long> applicationIds) {
    return mapper.findDatesByApplications(applicationIds).stream()
        .collect(
            Collectors.groupingBy(
                ApplicationDateRow::workDate, TreeMap::new, Collectors.counting()));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelAppliedOfWorker(Long memberId) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    return cancelAppliedInIdOrder(new TreeSet<>(mapper.findAppliedIdsOfApplicant(memberId)), now)
        .size();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelAppliedByMember(Long memberId) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    Set<Long> targetIds = new TreeSet<>(mapper.findAppliedIdsOfApplicant(memberId));
    List<Long> jobIds = jobService.idsOfPoster(memberId);
    if (!jobIds.isEmpty()) {
      targetIds.addAll(mapper.findAppliedIdsOfJobs(jobIds));
    }
    return cancelAppliedInIdOrder(targetIds, now).size();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelAppliedBetween(Long memberLowId, Long memberHighId) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    Set<Long> targetIds = new TreeSet<>(appliedIdsOfWorkerInJobsOf(memberLowId, memberHighId));
    targetIds.addAll(appliedIdsOfWorkerInJobsOf(memberHighId, memberLowId));
    return cancelAppliedInIdOrder(targetIds, now).size();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelAppliedOfStartedJobs(List<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return 0;
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    List<JobApplication> canceled =
        cancelAppliedInIdOrder(new TreeSet<>(mapper.findAppliedIdsOfJobs(jobIds)), now);
    if (canceled.isEmpty()) {
      return 0;
    }
    Map<Long, String> titles =
        jobService.findTitles(
            new TreeSet<>(canceled.stream().map(JobApplication::getJobPostId).toList()));
    notificationService.notifyEach(
        NotificationType.APPLICATION_RECRUITING_CLOSED,
        canceled.stream()
            .map(application ->
                new NotificationDraft(
                    application.getApplicantId(),
                    application.getJobPostId(),
                    application.getId(),
                    titles.get(application.getJobPostId()),
                    null))
            .toList());
    return canceled.size();
  }

  @Transactional(readOnly = true)
  public List<ExpirableApplication> findExpireTargets(LocalDate targetDate) {
    LocalDateTime appliedBefore =
        targetDate.minusDays(ApplicationPolicy.RESPONSE_DEADLINE_DAYS - 1).atStartOfDay();
    return mapper.findExpirableApplications(appliedBefore);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<Long> expireUnanswered(List<ExpirableApplication> targets) {
    if (targets.isEmpty()) {
      return List.of();
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    List<Long> jobIds =
        new ArrayList<>(
            new TreeSet<>(targets.stream().map(ExpirableApplication::jobPostId).toList()));
    Map<Long, JobPost> jobs = new TreeMap<>();
    for (JobPost job : jobService.lockAvailableForUpdate(jobIds)) {
      jobs.put(job.getId(), job);
    }
    List<ExpirableApplication> availableTargets =
        targets.stream().filter(target -> jobs.containsKey(target.jobPostId())).toList();
    int skippedCount = targets.size() - availableTargets.size();
    if (skippedCount > 0) {
      List<Long> skippedJobIds =
          targets.stream()
              .map(ExpirableApplication::jobPostId)
              .filter(jobId -> !jobs.containsKey(jobId))
              .distinct()
              .sorted()
              .toList();
      log.warn(
          "응답 기한 만료 공고 일부를 잠그지 못해 건너뜁니다. applicationCount={}, jobPostIds={}",
          skippedCount,
          skippedJobIds);
    }
    return expireOfLockedJobs(jobs, availableTargets, now, false);
  }

  @Transactional
  public List<Long> expireUnansweredOfJob(Long jobId, List<ExpirableApplication> targets) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    return expireOfLockedJobs(Map.of(jobId, jobService.lockForUpdate(jobId)), targets, now, true);
  }

  private List<Long> expireOfLockedJobs(
      Map<Long, JobPost> jobs,
      List<ExpirableApplication> targets,
      LocalDateTime now,
      boolean waitForLock) {
    if (targets.isEmpty()) {
      return List.of();
    }
    List<Long> applicationIds =
        new ArrayList<>(new TreeSet<>(targets.stream().map(ExpirableApplication::id).toList()));
    List<JobApplication> locked =
        waitForLock
            ? mapper.findByIdsForUpdate(applicationIds)
            : mapper.findAvailableByIdsForUpdate(applicationIds);
    if (locked.size() < applicationIds.size()) {
      locked.forEach(application -> applicationIds.remove(application.getId()));
      log.warn("응답 기한 만료 지원 일부를 잠그지 못해 건너뜁니다. applicationIds={}", applicationIds);
    }
    if (locked.isEmpty()) {
      return List.of();
    }
    Set<Long> fullDateIds =
        new TreeSet<>(
            mapper.findIdsWithFullDate(locked.stream().map(JobApplication::getId).toList()));
    List<Long> expired = new ArrayList<>();
    List<NotificationDraft> drafts = new ArrayList<>();
    for (JobApplication application : locked) {
      if (application.getStatus() != ApplicationStatus.APPLIED
          || fullDateIds.contains(application.getId())) {
        continue;
      }
      JobPost job = jobs.get(application.getJobPostId());
      drafts.add(
          new NotificationDraft(
              application.getApplicantId(),
              job.getId(),
              application.getId(),
              job.getTitle(),
              null));
      expired.add(application.getId());
    }
    if (!expired.isEmpty()) {
      int updated = mapper.cancelLocked(expired, CanceledBy.SYSTEM, now, null);
      LockedRows.requireAll(expired, updated);
    }
    notificationService.notifyEach(NotificationType.APPLICATION_EXPIRED, drafts);
    return expired;
  }

  @Transactional(readOnly = true)
  public List<Long> findAutoAttendTargets(LocalDate targetDate) {
    return mapper.findAutoAttendTargetIds(
        targetDate.minusDays(AUTO_ATTEND_AFTER_DAYS),
        WorkSchedule.disputableCheckedFrom(targetDate.plusDays(1)));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int noticeAutoAttendance(LocalDate targetDate) {
    if (targetDate.plusDays(1).isBefore(today())) {
      return 0;
    }
    List<AttendanceNoticeTarget> targets =
        mapper.findAttendanceNoticeTargets(targetDate.minusDays(NOTICE_BEFORE_DAYS));
    List<NotificationDraft> drafts =
        targets.stream()
            .map(target ->
                new NotificationDraft(
                    target.posterId(),
                    target.jobPostId(),
                    target.applicationId(),
                    target.jobTitle(),
                    autoAttendanceNoticeKey(target.applicationId())))
            .toList();
    notificationService.notifyEach(NotificationType.AUTO_ATTENDANCE_SOON, drafts);
    return targets.size();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int remindWork(LocalDate targetDate) {
    LocalDate workDate = targetDate.plusDays(REMIND_BEFORE_DAYS);
    if (!workDate.isAfter(today())) {
      return 0;
    }
    String formattedWorkDate = WORK_DATE_FORMAT.format(workDate);
    List<NotificationDraft> drafts =
        mapper.findWorkReminderTargets(workDate).stream()
            .map(target ->
                new NotificationDraft(
                    target.workerId(),
                    target.jobPostId(),
                    target.applicationId(),
                    target.jobTitle(),
                    Map.of("workDate", formattedWorkDate),
                    "WORK_REMINDER:" + target.applicationId() + ":" + workDate))
            .toList();
    notificationService.notifyEach(NotificationType.WORK_REMINDER, drafts);
    return drafts.size();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void autoAttend(List<Long> applicationIds, LocalDate targetDate) {
    if (applicationIds.isEmpty()) {
      return;
    }
    Set<Long> ids = new TreeSet<>(applicationIds);
    List<JobApplication> found = mapper.findByIds(ids);
    if (found.size() != ids.size()) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    Set<Long> jobIds = new TreeSet<>();
    for (JobApplication application : found) {
      jobIds.add(application.getJobPostId());
    }
    Map<Long, JobPost> jobs =
        jobService.lockAllForUpdate(jobIds).stream()
            .collect(Collectors.toMap(JobPost::getId, Function.identity()));
    Set<Long> memberIds = new TreeSet<>();
    for (JobApplication application : found) {
      memberIds.add(application.getApplicantId());
      memberIds.add(jobs.get(application.getJobPostId()).getPosterId());
    }
    memberService.lockForShare(memberIds);
    List<JobApplication> locked = mapper.findByIdsForUpdate(ids);
    for (JobApplication application : locked) {
      if (application.getStatus() != ApplicationStatus.ACCEPTED) {
        throw new BusinessException(ErrorCode.INVALID_STATE);
      }
      JobPost job = jobs.get(application.getJobPostId());
      if (job.getLastWorkDate().plusDays(AUTO_ATTEND_AFTER_DAYS).isAfter(targetDate)) {
        throw new BusinessException(ErrorCode.INVALID_STATE);
      }
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    Set<Long> attendedScheduleIds = attendPendingSchedules(ids, now);
    Map<Long, List<WorkSchedule>> schedulesByApplication =
        mapper.findSchedulesByApplications(ids).stream()
            .collect(Collectors.groupingBy(WorkSchedule::applicationId));
    List<Long> completedIds = new ArrayList<>();
    List<Long> noShowIds = new ArrayList<>();
    for (Long id : ids) {
      List<WorkSchedule> applicationSchedules = schedulesByApplication.getOrDefault(id, List.of());
      if (applicationSchedules.stream()
          .anyMatch(
              s -> s.attendance() == Attendance.DISPUTED || s.disputable(targetDate.plusDays(1)))) {
        continue;
      }
      boolean attended =
          applicationSchedules.stream().anyMatch(s -> s.attendance() == Attendance.ATTENDED);
      (attended ? completedIds : noShowIds).add(id);
    }
    if (!completedIds.isEmpty()) {
      int updated = mapper.finishLocked(completedIds, ApplicationStatus.COMPLETED, now);
      LockedRows.requireAll(completedIds, updated);
    }
    if (!noShowIds.isEmpty()) {
      int updated = mapper.finishLocked(noShowIds, ApplicationStatus.NO_SHOW, now);
      LockedRows.requireAll(noShowIds, updated);
    }
    settlementService.createForAll(completedIds);
    List<JobApplication> autoAttended =
        locked.stream()
            .filter(application ->
                schedulesByApplication.getOrDefault(application.getId(), List.of()).stream()
                    .anyMatch(schedule -> attendedScheduleIds.contains(schedule.id())))
            .toList();
    notifyUnnoticedAutoAttendance(autoAttended, jobs);
  }

  private void notifyUnnoticedAutoAttendance(
      List<JobApplication> autoAttended, Map<Long, JobPost> jobs) {
    Set<String> noticedKeys =
        notificationService.existingDedupeKeys(
            autoAttended.stream()
                .map(application -> autoAttendanceNoticeKey(application.getId()))
                .toList());
    List<NotificationDraft> drafts =
        autoAttended.stream()
            .filter(
                application -> !noticedKeys.contains(autoAttendanceNoticeKey(application.getId())))
            .map(application -> {
              JobPost job = jobs.get(application.getJobPostId());
              return new NotificationDraft(
                  job.getPosterId(), job.getId(), application.getId(), job.getTitle(), null);
            })
            .toList();
    notificationService.notifyEach(NotificationType.AUTO_ATTENDED, drafts);
  }

  private static String autoAttendanceNoticeKey(Long applicationId) {
    return "AUTO_ATTENDANCE_SOON:" + applicationId;
  }

  private Set<Long> attendPendingSchedules(Set<Long> applicationIds, LocalDateTime now) {
    List<Long> pendingIds = mapper.findPendingScheduleIdsByApplications(applicationIds);
    if (pendingIds.isEmpty()) {
      return Set.of();
    }
    List<Long> lockedIds = mapper.lockPendingSchedulesForUpdate(pendingIds);
    if (!lockedIds.isEmpty()) {
      int updated = mapper.attendLocked(lockedIds, now);
      LockedRows.requireAll(lockedIds, updated);
    }
    return Set.copyOf(lockedIds);
  }

  private List<Long> appliedIdsOfWorkerInJobsOf(Long workerId, Long posterId) {
    List<Long> jobIds = jobService.idsOfPoster(posterId);
    if (jobIds.isEmpty()) {
      return List.of();
    }
    return mapper.findAppliedIdsOfApplicantInJobs(workerId, jobIds);
  }

  private List<JobApplication> cancelAppliedInIdOrder(Set<Long> targetIds, LocalDateTime now) {
    if (targetIds.isEmpty()) {
      return List.of();
    }
    List<JobApplication> canceled =
        mapper.findByIdsForUpdate(List.copyOf(targetIds)).stream()
            .filter(application -> application.getStatus() == ApplicationStatus.APPLIED)
            .toList();
    if (!canceled.isEmpty()) {
      List<Long> canceledIds = canceled.stream().map(JobApplication::getId).toList();
      int updated = mapper.cancelLocked(canceledIds, CanceledBy.SYSTEM, now, null);
      LockedRows.requireAll(canceledIds, updated);
    }
    return canceled;
  }

  @Transactional
  public ApplicationItem reject(Long applicationId, Long posterId, String reason) {
    JobApplication found = mapper.findById(applicationId);
    if (found == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockOwnedForUpdate(found.getJobPostId(), posterId);
    JobApplication application = mapper.findByIdForUpdate(applicationId);
    if (application.getStatus() != ApplicationStatus.APPLIED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    LockedRows.requireOne(mapper.reject(applicationId, now, reason));
    notificationService.notify(
        application.getApplicantId(),
        NotificationType.APPLICATION_REJECTED,
        job.getId(),
        applicationId,
        job.getTitle());
    return converter.toPosterItem(
        mapper.findRowById(applicationId, today()), today(), mapper.findWorkDates(applicationId));
  }

  @Retryable(includes = DeadlockLoserDataAccessException.class, maxRetries = 1, delay = 50)
  @Transactional
  public ApplicationItem accept(Long applicationId, Long posterId) {
    JobApplication found = mapper.findById(applicationId);
    if (found == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockOwnedForUpdate(found.getJobPostId(), posterId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    List<LocalDate> workDates = mapper.findWorkDates(applicationId);
    requireAcceptable(job, workDates, now.toLocalDate());
    memberService.lockForShare(
        List.of(found.getApplicantId(), job.getPosterId()), found.getApplicantId());
    JobApplication application = mapper.findByIdForUpdate(applicationId);
    if (application.getStatus() != ApplicationStatus.APPLIED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    confirm(applicationId, application.getApplicantId(), job, workDates, now);
    notificationService.notify(
        application.getApplicantId(),
        NotificationType.APPLICATION_ACCEPTED,
        job.getId(),
        applicationId,
        job.getTitle());
    return converter.toPosterItem(mapper.findRowById(applicationId, today()), today(), workDates);
  }

  @Transactional
  public Long acceptOffered(
      JobPost lockedJob, Long workerId, List<LocalDate> workDates, LocalDateTime acceptedAt) {
    requireAcceptable(lockedJob, workDates, acceptedAt.toLocalDate());
    if (mapper.existsActive(lockedJob.getId(), workerId)) {
      throw new BusinessException(ErrorCode.DUPLICATE, ALREADY_APPLIED);
    }
    if (mapper.existsRejected(lockedJob.getId(), workerId)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    JobApplication application = JobApplication.apply(lockedJob.getId(), workerId, acceptedAt);
    mapper.insert(application);
    mapper.insertDates(application.getId(), workDates);
    confirm(application.getId(), workerId, lockedJob, workDates, acceptedAt);
    return application.getId();
  }

  private void confirm(
      Long applicationId,
      Long workerId,
      JobPost job,
      List<LocalDate> workDates,
      LocalDateTime now) {
    insertSchedules(applicationId, workerId, workDates);
    LockedRows.requireOne(mapper.accept(applicationId, now));
    jobService.increaseAccepted(job, workDates);
  }

  private void insertSchedules(Long applicationId, Long workerId, List<LocalDate> workDates) {
    try {
      mapper.insertSchedules(applicationId, workerId, NewSchedule.forDates(workDates));
    } catch (DuplicateKeyException e) {
      throw new BusinessException(ErrorCode.SCHEDULE_CONFLICT);
    }
  }

  private void requireAcceptable(JobPost job, List<LocalDate> workDates, LocalDate today) {
    if (job.getStatus() != JobStatus.OPEN && job.getStatus() != JobStatus.CLOSED) {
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

  @Transactional(readOnly = true)
  public PageResponse<ApplicationItem> listMine(
      Long workerId, ApplicationStatus status, PageRequest page) {
    LocalDate today = today();
    List<ApplicationRow> rows = mapper.findMineRows(workerId, status, page.size(), page.offset());
    Map<Long, List<LocalDate>> workDates = workDatesOf(rows);
    List<ApplicationItem> content =
        rows.stream()
            .map(row -> converter.toWorkerItem(row, today, workDates.get(row.id())))
            .toList();
    return PageResponse.of(content, page, () -> mapper.countMine(workerId, status));
  }

  @Transactional(readOnly = true)
  public TodayWork getTodayWork(Long workerId) {
    LocalDate today = today();
    WorkSchedule schedule = mapper.findScheduleOfWorkerOn(workerId, today);
    if (schedule == null) {
      return new TodayWork(null);
    }
    ApplicationRow row = mapper.findRowById(schedule.applicationId(), today);
    if (row.status() != ApplicationStatus.ACCEPTED) {
      return new TodayWork(null);
    }
    return new TodayWork(
        converter.toWorkerItem(
            row, today, mapper.findWorkDates(row.id()), toMyScheduleItem(schedule, today)));
  }

  @Transactional(readOnly = true)
  public PageResponse<ApplicationItem> listByJob(
      Long jobId,
      Long posterId,
      ApplicationStatus status,
      LocalDate workDate,
      ApplicantSort sort,
      PageRequest page) {
    Long jobPosterId = mapper.findPosterIdOfJob(jobId);
    if (jobPosterId == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!posterId.equals(jobPosterId)) {
      throw notParty(jobId, posterId);
    }
    LocalDate today = today();
    List<ApplicationRow> rows =
        mapper.findByJobRows(
            jobId, status, workDate, today, sort.orderBy(), page.size(), page.offset());
    Map<Long, List<LocalDate>> workDates = workDatesOf(rows);
    List<ApplicationItem> content =
        rows.stream()
            .map(row -> converter.toPosterItem(row, today, workDates.get(row.id())))
            .toList();
    return PageResponse.of(content, page, () -> mapper.countByJob(jobId, status, workDate));
  }

  @Transactional(readOnly = true)
  public List<ScheduleItem> getSchedules(Long applicationId, Long actorId) {
    LocalDate today = today();
    ApplicationRow row = mapper.findRowById(applicationId, today);
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!actorId.equals(row.applicantId()) && !actorId.equals(row.posterId())) {
      throw notParty(row.jobId(), actorId);
    }
    boolean viewerIsPoster = actorId.equals(row.posterId());
    boolean accepted = row.status() == ApplicationStatus.ACCEPTED;
    Map<Long, ScheduleDisputeRow> disputes = disputesBySchedule(applicationId);
    return mapper.findSchedulesByApplication(applicationId).stream()
        .map(schedule ->
            toScheduleItem(
                schedule,
                viewerIsPoster,
                today,
                !viewerIsPoster && accepted && schedule.disputable(today),
                disputes.get(schedule.id())))
        .toList();
  }

  @Transactional
  public AttendanceResult checkAttendance(
      Long scheduleId, Long posterId, AttendanceRequest request) {
    ScheduleOwner owner = mapper.findScheduleOwner(scheduleId);
    if (owner == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockOwnedForUpdate(owner.jobPostId(), posterId);
    memberService.lockForShare(List.of(owner.applicantId(), job.getPosterId()));
    JobApplication application = mapper.findByIdForUpdate(owner.applicationId());
    if (application.getStatus() != ApplicationStatus.ACCEPTED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    WorkSchedule schedule = mapper.findScheduleByIdForUpdate(scheduleId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (schedule == null || schedule.attendance() != Attendance.PENDING) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (now.toLocalDate().isBefore(schedule.workDate())) {
      throw new BusinessException(ErrorCode.INVALID_STATE, BEFORE_WORK_DATE_REASON);
    }
    if (request.attendance() == AttendanceChoice.NO_SHOW) {
      if (now.isBefore(schedule.workDate().atTime(job.getStartTime()))) {
        throw new BusinessException(ErrorCode.INVALID_STATE, BEFORE_START_TIME_REASON);
      }
      if (now.toLocalDate().isAfter(WorkSchedule.noShowDeadline(job.getLastWorkDate()))) {
        throw new BusinessException(ErrorCode.INVALID_STATE, PAST_NO_SHOW_DEADLINE_REASON);
      }
      if (schedule.checkinType() == CheckinType.CODE) {
        throw new BusinessException(ErrorCode.INVALID_STATE, CODE_CHECKED_REASON);
      }
    }
    LockedRows.requireOne(
        mapper.markAttendance(
            scheduleId,
            Attendance.PENDING,
            request.attendance().attendance(),
            now,
            CheckedBy.POSTER));
    FinishResult finish = finishIfAllChecked(application.getId(), now);
    if (request.attendance() == AttendanceChoice.NO_SHOW) {
      notificationService.notify(
          owner.applicantId(),
          NotificationType.ATTENDANCE_NO_SHOW,
          job.getId(),
          application.getId(),
          job.getTitle(),
          Map.of("workDate", WORK_DATE_FORMAT.format(schedule.workDate())));
    }
    WorkSchedule checked =
        schedule.withAttendance(request.attendance().attendance(), now, CheckedBy.POSTER);
    return new AttendanceResult(
        toScheduleItem(checked, true, now.toLocalDate(), false, null),
        AttendanceResult.AttendanceApplicationStatus.from(finish.status()),
        finish.settlementId());
  }

  @Transactional
  public CheckInResult checkIn(Long scheduleId, Long workerId, CheckInRequest request) {
    ScheduleOwner owner = mapper.findScheduleOwner(scheduleId);
    if (owner == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockForUpdate(owner.jobPostId());
    if (!workerId.equals(owner.applicantId())) {
      throw notParty(job.getId(), workerId);
    }
    JobApplication application = mapper.findByIdForUpdate(owner.applicationId());
    if (application.getStatus() != ApplicationStatus.ACCEPTED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    WorkSchedule schedule = mapper.findScheduleByIdForUpdate(scheduleId);
    if (schedule == null
        || schedule.attendance() != Attendance.PENDING
        || schedule.checkinAt() != null) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (!now.toLocalDate().equals(schedule.workDate())) {
      throw new BusinessException(ErrorCode.INVALID_STATE, NOT_WORK_DATE_REASON);
    }
    String code = request.code();
    if (code != null && schedule.checkinFailCount() >= CHECKIN_FAIL_LIMIT) {
      throw new BusinessException(ErrorCode.INVALID_STATE, CHECKIN_LIMIT_REASON);
    }
    if (code != null && !code.equals(schedule.checkinCode())) {
      mapper.increaseCheckinFailCount(scheduleId);
      return new CheckInResult.CodeMismatch();
    }
    CheckinType type = code == null ? CheckinType.SELF : CheckinType.CODE;
    LockedRows.requireOne(mapper.markCheckin(scheduleId, now, type));
    WorkSchedule checkedIn =
        new WorkSchedule(
            schedule.id(),
            schedule.applicationId(),
            schedule.workerId(),
            schedule.workDate(),
            schedule.attendance(),
            schedule.checkedAt(),
            schedule.checkedBy(),
            schedule.startTime(),
            now,
            type,
            schedule.checkinCode(),
            schedule.checkinFailCount());
    return new CheckInResult.CheckedIn(
        toScheduleItem(checkedIn, false, now.toLocalDate(), false, null));
  }

  @Transactional
  public ScheduleItem dispute(Long scheduleId, Long workerId, DisputeRequest request) {
    ScheduleOwner owner = mapper.findScheduleOwner(scheduleId);
    if (owner == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockForUpdate(owner.jobPostId());
    if (!workerId.equals(owner.applicantId())) {
      throw notParty(job.getId(), workerId);
    }
    memberService.lockForShare(List.of(owner.applicantId(), job.getPosterId()));
    JobApplication application = mapper.findByIdForUpdate(owner.applicationId());
    if (application.getStatus() != ApplicationStatus.ACCEPTED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    WorkSchedule schedule = mapper.findScheduleByIdForUpdate(scheduleId);
    if (schedule == null || !schedule.reportedNoShow()) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (!schedule.disputable(now.toLocalDate())) {
      throw new BusinessException(ErrorCode.INVALID_STATE, DISPUTE_DEADLINE_PASSED_REASON);
    }
    LockedRows.requireOne(mapper.markDisputed(scheduleId));
    mapper.insertDispute(
        new NewDispute(
            scheduleId,
            application.getId(),
            workerId,
            job.getPosterId(),
            request.reason(),
            schedule.checkedAt(),
            now));
    notificationService.notify(
        job.getPosterId(),
        NotificationType.ATTENDANCE_DISPUTED,
        job.getId(),
        application.getId(),
        job.getTitle(),
        Map.of("workDate", WORK_DATE_FORMAT.format(schedule.workDate())));
    WorkSchedule disputed =
        schedule.withAttendance(Attendance.DISPUTED, schedule.checkedAt(), schedule.checkedBy());
    return toScheduleItem(
        disputed,
        false,
        now.toLocalDate(),
        false,
        disputesBySchedule(application.getId()).get(scheduleId));
  }

  @Transactional(readOnly = true)
  public PageResponse<AttendanceDisputeItem> listDisputes(DisputeStatus status, PageRequest page) {
    List<AttendanceDisputeItem> content =
        mapper.findDisputeRows(status, page.size(), page.offset()).stream()
            .map(ApplicationService::toDisputeItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countDisputes(status));
  }

  @Transactional(readOnly = true)
  public AttendanceDisputeAdminDetail getDispute(Long disputeId) {
    DisputeRow row = mapper.findDisputeRow(disputeId);
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    Map<Long, ScheduleDisputeRow> disputes = disputesBySchedule(row.applicationId());
    List<ScheduleItem> schedules =
        mapper.findSchedulesByApplication(row.applicationId()).stream()
            .map(schedule -> toAdminScheduleItem(schedule, disputes.get(schedule.id())))
            .toList();
    return toDisputeDetail(row, schedules);
  }

  @Transactional
  public AttendanceDisputeAdminDetail resolveDispute(
      Long disputeId, Long adminId, boolean accept, String comment) {
    DisputeOwner owner = mapper.findDisputeOwner(disputeId);
    if (owner == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockForUpdate(owner.jobPostId());
    memberService.lockForShare(List.of(owner.posterId(), owner.workerId(), adminId));
    mapper.findByIdForUpdate(owner.applicationId());
    mapper.findScheduleByIdForUpdate(owner.scheduleId());
    if (mapper.findDisputeStatusForUpdate(disputeId) != DisputeStatus.RECEIVED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    LockedRows.requireOne(
        mapper.markAttendance(
            owner.scheduleId(),
            Attendance.DISPUTED,
            accept ? Attendance.ATTENDED : Attendance.NO_SHOW,
            now,
            CheckedBy.ADMIN));
    LockedRows.requireOne(
        mapper.resolveDispute(
            disputeId,
            accept ? DisputeStatus.ACCEPTED : DisputeStatus.DISMISSED,
            adminId,
            comment,
            now));
    finishIfAllChecked(owner.applicationId(), now);
    Map<String, String> params =
        Map.of(
            "workDate",
            WORK_DATE_FORMAT.format(mapper.findDisputeRow(disputeId).workDate()),
            "result",
            accept ? "인정했습니다" : "기각했습니다");
    for (Map.Entry<Long, NotificationType> target :
        List.of(
            Map.entry(owner.posterId(), NotificationType.DISPUTE_RESULT_TO_POSTER),
            Map.entry(owner.workerId(), NotificationType.DISPUTE_RESULT_TO_WORKER))) {
      notificationService.notify(
          target.getKey(),
          target.getValue(),
          job.getId(),
          owner.applicationId(),
          job.getTitle(),
          params);
    }
    return getDispute(disputeId);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public FinishResult finishIfAllChecked(Long applicationId, LocalDateTime now) {
    List<WorkSchedule> schedules = mapper.findSchedulesByApplication(applicationId);
    boolean open =
        schedules.stream()
            .anyMatch(s ->
                s.attendance() == Attendance.PENDING
                    || s.attendance() == Attendance.DISPUTED
                    || s.disputable(now.toLocalDate()));
    if (open) {
      return new FinishResult(ApplicationStatus.ACCEPTED, null);
    }
    return finish(applicationId, schedules, now);
  }

  private FinishResult finish(Long applicationId, List<WorkSchedule> schedules, LocalDateTime now) {
    boolean anyAttended = schedules.stream().anyMatch(s -> s.attendance() == Attendance.ATTENDED);
    ApplicationStatus finished =
        anyAttended ? ApplicationStatus.COMPLETED : ApplicationStatus.NO_SHOW;
    LockedRows.requireOne(mapper.finish(applicationId, finished, now));
    Long settlementId =
        settlementService.createFor(applicationId).map(SettlementItem::id).orElse(null);
    return new FinishResult(finished, settlementId);
  }

  private ScheduleItem toMyScheduleItem(WorkSchedule schedule, LocalDate today) {
    return toScheduleItem(
        schedule,
        false,
        today,
        schedule.disputable(today),
        disputesBySchedule(schedule.applicationId()).get(schedule.id()));
  }

  private Map<Long, ScheduleDisputeRow> disputesBySchedule(Long applicationId) {
    return mapper.findDisputesByApplication(applicationId).stream()
        .collect(Collectors.toMap(ScheduleDisputeRow::scheduleId, Function.identity()));
  }

  private Map<Long, List<LocalDate>> workDatesOf(List<ApplicationRow> rows) {
    if (rows.isEmpty()) {
      return Map.of();
    }
    return mapper.findDatesByApplications(rows.stream().map(ApplicationRow::id).toList()).stream()
        .collect(
            Collectors.groupingBy(
                ApplicationDateRow::applicationId,
                Collectors.mapping(ApplicationDateRow::workDate, Collectors.toList())));
  }

  private LocalDate today() {
    return LocalDate.now(clock);
  }

  private static ScheduleItem toScheduleItem(
      WorkSchedule schedule,
      boolean viewerIsPoster,
      LocalDate today,
      boolean disputable,
      ScheduleDisputeRow dispute) {
    boolean pendingToday =
        schedule.attendance() == Attendance.PENDING && schedule.workDate().equals(today);
    boolean showCode = viewerIsPoster && pendingToday && schedule.checkinType() != CheckinType.CODE;
    boolean checkinAvailable = !viewerIsPoster && pendingToday && schedule.checkinAt() == null;
    return buildScheduleItem(
        schedule,
        showCode ? schedule.checkinCode() : null,
        checkinAvailable,
        checkinAvailable && schedule.checkinFailCount() < CHECKIN_FAIL_LIMIT,
        disputable,
        dispute);
  }

  private static ScheduleItem toAdminScheduleItem(
      WorkSchedule schedule, ScheduleDisputeRow dispute) {
    return buildScheduleItem(schedule, null, false, false, false, dispute);
  }

  private static ScheduleItem buildScheduleItem(
      WorkSchedule schedule,
      String checkinCode,
      boolean checkinAvailable,
      boolean codeInputAvailable,
      boolean disputable,
      ScheduleDisputeRow dispute) {
    LocalDateTime checkedAt = schedule.checkedAt();
    LocalDateTime checkinAt = schedule.checkinAt();
    OffsetDateTime offset =
        checkedAt == null ? null : checkedAt.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
    return new ScheduleItem(
        schedule.id(),
        schedule.applicationId(),
        schedule.workDate(),
        schedule.attendance(),
        offset,
        schedule.checkedBy(),
        schedule
            .workDate()
            .atTime(schedule.startTime())
            .atZone(ClockConfig.SERVICE_ZONE)
            .toOffsetDateTime(),
        checkinAt == null ? null : checkinAt.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime(),
        schedule.checkinType(),
        checkinCode,
        checkinAvailable,
        codeInputAvailable,
        disputable,
        dispute == null ? null : toScheduleDispute(dispute));
  }

  private static OffsetDateTime offset(LocalDateTime time) {
    return time == null ? null : time.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }

  private static AttendanceDisputeItem toDisputeItem(DisputeRow row) {
    return new AttendanceDisputeItem(
        row.id(),
        row.scheduleId(),
        row.applicationId(),
        row.workDate(),
        new DisputeJobRef(row.jobId(), row.jobTitle()),
        new DisputeMemberRef(row.posterId(), row.posterName()),
        new DisputeMemberRef(row.workerId(), row.workerName()),
        row.status(),
        offset(row.createdAt()),
        offset(row.processedAt()));
  }

  private static AttendanceDisputeAdminDetail toDisputeDetail(
      DisputeRow row, List<ScheduleItem> schedules) {
    return new AttendanceDisputeAdminDetail(
        row.id(),
        row.scheduleId(),
        row.applicationId(),
        row.workDate(),
        new DisputeJobRef(row.jobId(), row.jobTitle()),
        new DisputeMemberRef(row.posterId(), row.posterName()),
        new DisputeMemberRef(row.workerId(), row.workerName()),
        row.status(),
        offset(row.createdAt()),
        offset(row.processedAt()),
        row.reason(),
        row.startTime(),
        offset(row.checkinAt()),
        row.checkinType(),
        offset(row.noShowAt()),
        schedules,
        row.adminId() == null ? null : new DisputeMemberRef(row.adminId(), row.adminName()),
        row.adminComment());
  }

  private static ScheduleDispute toScheduleDispute(ScheduleDisputeRow dispute) {
    LocalDateTime processedAt = dispute.processedAt();
    return new ScheduleDispute(
        dispute.id(),
        dispute.status(),
        dispute.reason(),
        dispute.adminComment(),
        dispute.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime(),
        processedAt == null
            ? null
            : processedAt.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime());
  }

  private CanceledBy canceledBy(JobApplication application, JobPost job, Long actorId) {
    if (actorId.equals(application.getApplicantId())) {
      return CanceledBy.APPLICANT;
    }
    if (actorId.equals(job.getPosterId())) {
      return CanceledBy.POSTER;
    }
    throw notParty(job.getId(), actorId);
  }

  private BusinessException notParty(Long jobId, Long actorId) {
    jobService.requireViewable(jobId, new Viewer(actorId, false));
    return new BusinessException(ErrorCode.FORBIDDEN);
  }

  private List<LocalDate> lockViewableApplicant(
      Long jobId, Long posterId, Long workerId, List<LocalDate> chosen) {
    BusinessException notActive = null;
    try {
      memberService.lockForShare(List.of(workerId, posterId), workerId);
    } catch (BusinessException e) {
      notActive = e;
    }
    jobService.requireViewable(jobId, new Viewer(workerId, false));
    List<LocalDate> workDates = jobService.requireWorkDatesOf(jobId, chosen);
    if (notActive != null) {
      throw notActive;
    }
    return workDates;
  }
}
