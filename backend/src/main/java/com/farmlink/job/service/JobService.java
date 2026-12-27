package com.farmlink.job.service;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.CountedCursorPage;
import com.farmlink.common.dto.CursorRequest;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.PatchField;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.JobFilesDeletedEvent;
import com.farmlink.common.file.StoredFile;
import com.farmlink.common.file.ValidatedFile;
import com.farmlink.common.privacy.PersonalDataMasker;
import com.farmlink.common.search.LikeEscaper;
import com.farmlink.common.sql.LockedRows;
import com.farmlink.job.domain.CloseRecruitingTarget;
import com.farmlink.job.domain.JobCanceledEvent;
import com.farmlink.job.domain.JobCursor;
import com.farmlink.job.domain.JobDateSlotRow;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobDistanceCursor;
import com.farmlink.job.domain.JobFileRow;
import com.farmlink.job.domain.JobFileViewRow;
import com.farmlink.job.domain.JobPay;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobPostFile;
import com.farmlink.job.domain.JobScanEndRow;
import com.farmlink.job.domain.JobSort;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobSummaryRow;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.domain.OpenDateRow;
import com.farmlink.job.dto.DateSlot;
import com.farmlink.job.dto.JobCancelRequest;
import com.farmlink.job.dto.JobCreateRequest;
import com.farmlink.job.dto.JobDateCount;
import com.farmlink.job.dto.JobDateCountRequest;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.dto.JobFileContent;
import com.farmlink.job.dto.JobFileItem;
import com.farmlink.job.dto.JobInputRules;
import com.farmlink.job.dto.JobSearchLocation;
import com.farmlink.job.dto.JobSearchRequest;
import com.farmlink.job.dto.JobSummary;
import com.farmlink.job.dto.JobUpdateRequest;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.dto.MyOpenDates;
import com.farmlink.job.dto.PendingApplications;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.mapper.JobQuestionMapper;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.NoSuchFileException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class JobService {

  private static final Logger log = LoggerFactory.getLogger(JobService.class);
  private static final int BLIND_REVIEW_DAYS = 7;
  private static final int SCAN_MAX = 20_000;
  private static final String OFFERED_EDIT_MESSAGE = "응답을 기다리는 제안이 있어서 설명과 사진만 고칠 수 있어요.";
  private static final String OFFERED_DELETE_MESSAGE = "응답을 기다리는 제안이 있어서 삭제할 수 없어요. 제안을 철회해 주세요.";

  private final JobMapper mapper;
  private final JobQuestionMapper questionMapper;
  private final MemberService memberService;
  private final CommonCodeService commonCodeService;
  private final JobDetailConverter converter;
  private final ApplicationActivityChecker activityChecker;
  private final OfferActivityChecker offerChecker;
  private final ReportedJobChecker reportChecker;
  private final FileStorage fileStorage;
  private final ApplicationEventPublisher eventPublisher;
  private final NotificationService notificationService;
  private final Clock clock;

  public JobService(
      JobMapper mapper,
      JobQuestionMapper questionMapper,
      MemberService memberService,
      CommonCodeService commonCodeService,
      JobDetailConverter converter,
      ObjectProvider<ApplicationActivityChecker> activityChecker,
      ObjectProvider<OfferActivityChecker> offerChecker,
      ObjectProvider<ReportedJobChecker> reportChecker,
      FileStorage fileStorage,
      ApplicationEventPublisher eventPublisher,
      NotificationService notificationService,
      Clock clock) {
    this.mapper = mapper;
    this.questionMapper = questionMapper;
    this.memberService = memberService;
    this.commonCodeService = commonCodeService;
    this.converter = converter;
    this.activityChecker = activityChecker.getIfAvailable(NoApplicationActivityChecker::new);
    this.offerChecker = offerChecker.getIfAvailable(NoOfferActivityChecker::new);
    this.reportChecker = reportChecker.getIfAvailable(NoReportedJobChecker::new);
    this.fileStorage = fileStorage;
    this.eventPublisher = eventPublisher;
    this.notificationService = notificationService;
    this.clock = clock;
  }

  @Transactional
  public JobDetail create(Long posterId, JobCreateRequest request, String requestKey) {
    if (requestKey != null) {
      if (!requestKey.matches(JobInputRules.REQUEST_KEY_PATTERN)) {
        throw new BusinessException(
            ErrorCode.INVALID_INPUT,
            ErrorCode.INVALID_INPUT.message(),
            List.of(
                new FieldError(
                    JobInputRules.REQUEST_KEY_HEADER, JobInputRules.REQUEST_KEY_MESSAGE)));
      }
      JobDetail first = firstJobOf(posterId, requestKey);
      if (first != null) {
        return first;
      }
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    List<LocalDate> workDates = validWorkDates(request.workDates(), now.toLocalDate());
    int dailyWage =
        validDailyWage(
            request.startTime(),
            request.endTime(),
            request.restMinutes(),
            request.dailyWage(),
            request.hourlyWage());
    commonCodeService.requireActive("REGION", request.regionCode(), "regionCode");
    commonCodeService.requireActive("CROP", request.cropCode(), "cropCode");
    commonCodeService.requireActive("WORK_TYPE", request.workTypeCode(), "workTypeCode");
    requireActivePoster(posterId);
    if (mapper.countByPosterSince(posterId, now.toLocalDate().atStartOfDay())
        >= JobInputRules.JOBS_PER_DAY_MAX) {
      throw new BusinessException(ErrorCode.DAILY_LIMIT);
    }
    JobPost post =
        JobPost.create(
            posterId,
            request.title(),
            request.regionCode(),
            request.cropCode(),
            request.workTypeCode(),
            request.address(),
            request.latitude(),
            request.longitude(),
            request.startTime(),
            request.endTime(),
            request.restMinutes(),
            request.headcount(),
            dailyWage,
            request.hourlyWage(),
            request.description(),
            request.workDetail(),
            workDates.get(0),
            workDates.get(workDates.size() - 1),
            requestKey,
            now);
    try {
      mapper.insert(post);
    } catch (DuplicateKeyException e) {
      JobDetail first = requestKey == null ? null : firstJobOf(posterId, requestKey);
      if (first == null) {
        throw e;
      }
      return first;
    }
    mapper.insertWorkDates(post.getId(), workDates);
    return converter.toPosterView(
        mapper.findDetailRow(post.getId(), today()), mapper.findDateSlots(post.getId()));
  }

  private JobDetail firstJobOf(Long posterId, String requestKey) {
    Long jobId = mapper.findIdByRequestKey(posterId, requestKey);
    JobDetailRow row = jobId == null ? null : mapper.findDetailRow(jobId, today());
    List<DateSlot> dateSlots = row == null ? List.of() : mapper.findDateSlots(jobId);
    if (dateSlots.isEmpty()) {
      return null;
    }
    return converter.toDetail(
        row, dateSlots, mapper.findFiles(jobId), new Viewer(posterId, false), null);
  }

  @Transactional(readOnly = true)
  public JobView requireViewable(Long jobId, Viewer viewer) {
    JobViewRow row = mapper.findViewRow(jobId);
    if (row == null || !viewable(row, viewer)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return new JobView(
        row.id(), row.posterId(), row.status(), row.firstWorkDate(), row.lastWorkDate());
  }

  @Transactional(readOnly = true)
  public JobDetail get(Long jobId, Long viewerId, boolean admin) {
    Viewer viewer = new Viewer(viewerId, admin);
    JobView view = requireViewable(jobId, viewer);
    JobDetailRow row = mapper.findDetailRow(view.id(), today());
    List<DateSlot> dateSlots = mapper.findDateSlots(view.id());
    if (row == null || dateSlots.isEmpty()) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    Long applicantId = viewerId != null && !admin ? viewerId : null;
    return converter.toDetail(row, dateSlots, mapper.findFiles(view.id()), viewer, applicantId);
  }

  @Transactional(readOnly = true)
  public PageResponse<JobSummary> listMine(Long posterId, JobStatus status, PageRequest page) {
    List<JobSummaryRow> rows =
        mapper.findMine(posterId, status, today(), page.size(), page.offset());
    List<Long> jobIds = rows.stream().map(JobSummaryRow::id).toList();
    Set<Long> jobIdsWithApplication =
        new HashSet<>(activityChecker.jobIdsWithAnyApplication(jobIds));
    jobIdsWithApplication.addAll(offerChecker.jobIdsWithOfferedOffer(jobIds));
    jobIdsWithApplication.addAll(reportChecker.jobIdsWithReport(jobIds));
    Map<Long, List<JobDateSlotRow>> dateSlots = dateSlotsByJob(jobIds);
    Map<Long, PendingApplications> pending = activityChecker.pendingByJob(jobIds);
    List<JobSummary> content =
        rows.stream()
            .map(row ->
                converter.toMineSummary(
                    row,
                    jobIdsWithApplication,
                    dateSlots.getOrDefault(row.id(), List.of()),
                    pending.getOrDefault(row.id(), PendingApplications.NONE)))
            .toList();
    return PageResponse.of(content, page, () -> mapper.countMine(posterId, status));
  }

  @Transactional(readOnly = true)
  public MyOpenDates findMyOpenDates(Long posterId) {
    List<OpenDateRow> rows = mapper.findEarliestOpenDates(posterId, today());
    if (rows.isEmpty()) {
      return MyOpenDates.NONE;
    }
    OpenDateRow first = rows.getFirst();
    return new MyOpenDates(
        first.jobPostId(), first.title(), rows.stream().map(OpenDateRow::workDate).toList());
  }

  private Map<Long, List<JobDateSlotRow>> dateSlotsByJob(List<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return Map.of();
    }
    return mapper.findDateSlotsByJobs(jobIds).stream()
        .collect(Collectors.groupingBy(JobDateSlotRow::jobPostId));
  }

  @Transactional(readOnly = true)
  public CountedCursorPage<JobSummary> search(
      JobSearchRequest request, Long viewerId, CursorRequest page) {
    requireSearchable(request, viewerId);
    LocalDate today = today();
    if (request.sort() == JobSort.distanceAsc) {
      return searchByDistance(request, viewerId, page, today);
    }
    JobCursor after = page.cursor() == null ? null : JobCursor.parse(page.cursor(), request.sort());
    boolean bounded = request.hasCondition() && !request.hasBasePoint();
    JobCursor scanEnd = bounded ? findScanEnd(request.sort(), after) : null;
    List<JobSummaryRow> found =
        findPage(request, viewerId, after, scanEnd, today, page.size() + 1, 0);
    boolean full = found.size() > page.size();
    List<JobSummaryRow> rows = full ? found.subList(0, page.size()) : found;
    JobCursor next = full ? JobCursor.after(rows.getLast(), request.sort()) : scanEnd;
    String nextCursor = next == null ? null : next.encode();
    return toPage(rows, nextCursor, after == null, full, scanEnd, request, viewerId, today);
  }

  private JobCursor findScanEnd(JobSort sort, JobCursor after) {
    List<JobScanEndRow> endAndNext = mapper.findScanEndAndNext(sort.orderBy(), after, SCAN_MAX - 1);
    return endAndNext.size() < 2 ? null : JobCursor.at(endAndNext.getFirst(), sort);
  }

  private CountedCursorPage<JobSummary> searchByDistance(
      JobSearchRequest request, Long viewerId, CursorRequest page, LocalDate today) {
    JobDistanceCursor start =
        page.cursor() == null ? JobDistanceCursor.START : JobDistanceCursor.parse(page.cursor());
    int size = Math.min(page.size(), JobDistanceCursor.DEPTH_MAX - start.offset());
    int nextOffset = start.offset() + size;
    List<JobSummaryRow> found =
        findPage(request, viewerId, null, null, today, size + 1, start.offset());
    List<JobSummaryRow> rows = found.subList(0, Math.min(found.size(), size));
    String nextCursor =
        found.size() > size && nextOffset < JobDistanceCursor.DEPTH_MAX
            ? new JobDistanceCursor(nextOffset).encode()
            : null;
    return toPage(
        rows, nextCursor, start.offset() == 0, nextCursor != null, null, request, viewerId, today);
  }

  private List<JobSummaryRow> findPage(
      JobSearchRequest request,
      Long viewerId,
      JobCursor after,
      JobCursor scanEnd,
      LocalDate today,
      int limit,
      int offset) {
    return mapper.search(
        likeKeyword(request),
        request.searchType().name(),
        request.regionCode(),
        request.cropCode(),
        request.workTypeCode(),
        request.dateFrom(),
        request.dateTo(),
        request.minWage(),
        wageTypeOf(request),
        viewerId,
        viewerId == null ? PersonalDataMasker.HIDDEN_NUMBER_IN_SQL : null,
        locationOf(request),
        request.sort().orderBy(),
        after,
        scanEnd,
        today,
        limit,
        offset);
  }

  private CountedCursorPage<JobSummary> toPage(
      List<JobSummaryRow> rows,
      String nextCursor,
      boolean first,
      boolean full,
      JobCursor scanEnd,
      JobSearchRequest request,
      Long viewerId,
      LocalDate today) {
    List<JobSummary> content =
        rows.stream().map(row -> converter.toSearchSummary(row, viewerId == null)).toList();
    if (!first) {
      return CountedCursorPage.next(content, nextCursor);
    }
    long total = full ? countUpToMax(request, viewerId, scanEnd, today) : content.size();
    return CountedCursorPage.first(content, nextCursor, total, scanEnd != null);
  }

  private long countUpToMax(
      JobSearchRequest request, Long viewerId, JobCursor scanEnd, LocalDate today) {
    return mapper.countSearch(
        likeKeyword(request),
        request.searchType().name(),
        request.regionCode(),
        request.cropCode(),
        request.workTypeCode(),
        request.dateFrom(),
        request.dateTo(),
        request.minWage(),
        wageTypeOf(request),
        viewerId,
        viewerId == null ? PersonalDataMasker.HIDDEN_NUMBER_IN_SQL : null,
        locationOf(request),
        scanEnd,
        today,
        CountedCursorPage.TOTAL_MAX);
  }

  @Transactional(readOnly = true)
  public List<JobDateCount> countByDate(JobDateCountRequest counts, Long viewerId) {
    JobSearchRequest request = counts.toSearch();
    requireSearchable(request, viewerId);
    return mapper.countByDate(
        likeKeyword(request),
        request.searchType().name(),
        request.regionCode(),
        request.cropCode(),
        request.workTypeCode(),
        request.dateFrom(),
        request.dateTo(),
        request.minWage(),
        wageTypeOf(request),
        viewerId,
        viewerId == null ? PersonalDataMasker.HIDDEN_NUMBER_IN_SQL : null,
        locationOf(request),
        today(),
        SCAN_MAX);
  }

  private static void requireSearchable(JobSearchRequest request, Long viewerId) {
    if (viewerId == null && request.needsLogin()) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED);
    }
  }

  private static String wageTypeOf(JobSearchRequest request) {
    return request.wageType() == null ? null : request.wageType().name();
  }

  private static String likeKeyword(JobSearchRequest request) {
    return request.keyword() == null ? null : LikeEscaper.escape(request.keyword());
  }

  private static JobSearchLocation locationOf(JobSearchRequest request) {
    return request.hasBasePoint()
        ? JobSearchLocation.of(
            request.lat().doubleValue(), request.lng().doubleValue(), request.radiusKm())
        : null;
  }

  @Transactional(readOnly = true)
  public PageResponse<JobSummary> listForAdmin(
      JobStatus status, String keyword, boolean blinded, PageRequest page) {
    String stripped = keyword == null ? "" : keyword.strip();
    String likeKeyword = stripped.isEmpty() ? null : LikeEscaper.escape(stripped);
    List<JobSummary> content =
        mapper
            .findForAdmin(status, likeKeyword, blinded, today(), page.size(), page.offset())
            .stream()
            .map(converter::toAdminSummary)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countForAdmin(status, likeKeyword, blinded));
  }

  @Transactional
  public JobDetail hide(Long jobId, ReasonRequest request, Long adminId) {
    JobView job = mapper.findForUpdate(jobId);
    if (job == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    memberService.lockForShare(List.of(adminId), adminId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    requireCancelable(job.status(), job.lastWorkDate(), now.toLocalDate());
    mapper.hidePost(jobId, request.reason(), adminId, now);
    eventPublisher.publishEvent(new JobCanceledEvent(jobId, now, request.reason(), true));
    notificationService.notify(
        job.posterId(), NotificationType.JOB_HIDDEN, jobId, null, mapper.findTitle(jobId));
    return get(jobId, adminId, true);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int closeExpired(LocalDate targetDate, List<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return 0;
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    List<Long> expiredIds = mapper.findExpiredOpenIdsIn(targetDate, jobIds);
    if (expiredIds.isEmpty()) {
      return 0;
    }
    List<Long> closingIds =
        mapper.findPostsForUpdate(expiredIds).stream()
            .filter(post ->
                post.getStatus() == JobStatus.OPEN && !post.getFirstWorkDate().isAfter(targetDate))
            .map(JobPost::getId)
            .toList();
    if (closingIds.isEmpty()) {
      return 0;
    }
    int updated = mapper.closeLocked(closingIds, now);
    LockedRows.requireAll(closingIds, updated);
    return closingIds.size();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int completeFinished(LocalDate targetDate, List<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return 0;
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    List<Long> candidates =
        mapper.findPostsForUpdate(new TreeSet<>(jobIds)).stream()
            .filter(post ->
                post.getStatus() == JobStatus.CLOSED && !post.getLastWorkDate().isAfter(targetDate))
            .map(JobPost::getId)
            .toList();
    if (candidates.isEmpty()) {
      return 0;
    }
    Set<Long> withAccepted = new HashSet<>(mapper.findIdsWithAcceptedIn(candidates));
    List<Long> completingIds =
        candidates.stream().filter(id -> !withAccepted.contains(id)).toList();
    if (completingIds.isEmpty()) {
      return 0;
    }
    int updated = mapper.completeLocked(completingIds, now);
    LockedRows.requireAll(completingIds, updated);
    return completingIds.size();
  }

  @Transactional(readOnly = true)
  public List<CloseRecruitingTarget> findCloseRecruitingTargets(LocalDate targetDate) {
    return mapper.findCloseRecruitingTargets(targetDate);
  }

  @Transactional(readOnly = true)
  public List<Long> idsOfStartedRecruiting(LocalDate targetDate, Collection<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return List.of();
    }
    return mapper.findStartedRecruitingIdsIn(targetDate, jobIds);
  }

  @Transactional(readOnly = true)
  public List<Long> findFinishedClosedTargets(LocalDate targetDate) {
    return mapper.findFinishedClosedIds(targetDate);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<Long> idsOfPoster(Long posterId) {
    return mapper.findIdsByPoster(posterId);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<Long> lockPostsOfPoster(Long memberId) {
    List<Long> locked = new ArrayList<>();
    for (Long postId : mapper.findIdsByPoster(memberId)) {
      if (mapper.findPostForUpdate(postId) != null) {
        locked.add(postId);
      }
    }
    return locked;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void clearPosts(Collection<Long> postIds) {
    if (postIds.isEmpty()) {
      return;
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    List<String> storedNames = new ArrayList<>();
    for (Long postId : postIds) {
      mapper.clearPost(postId, now);
      storedNames.addAll(mapper.findStoredNames(postId));
      mapper.deleteFilesOfPost(postId);
      questionMapper.findIdsByJob(postId).forEach(questionMapper::clearAnswer);
    }
    eventPublisher.publishEvent(new JobFilesDeletedEvent(storedNames));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void clearQuestionsOf(Long memberId) {
    questionMapper.findIdsByAsker(memberId).forEach(questionMapper::clearContent);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public boolean blind(Long jobId, LocalDateTime now) {
    JobPost post = lockForUpdate(jobId);
    boolean blindable = post.getStatus() == JobStatus.OPEN || post.getStatus() == JobStatus.CLOSED;
    if (!blindable || post.getBlindedAt() != null) {
      return false;
    }
    mapper.blindPost(jobId, now);
    notificationService.notify(
        post.getPosterId(), NotificationType.JOB_BLINDED, jobId, null, post.getTitle());
    return true;
  }

  @Transactional
  public JobDetail unblind(Long jobId, Long adminId) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (!restoreBlind(jobId, now)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    return get(jobId, adminId, true);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int restoreExpiredBlinds(LocalDate targetDate) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    LocalDateTime before = targetDate.minusDays(BLIND_REVIEW_DAYS - 1).atStartOfDay();
    int restored = 0;
    for (Long jobId : mapper.findExpiredBlindIds(before)) {
      if (restoreBlind(jobId, now)) {
        restored++;
      }
    }
    return restored;
  }

  private boolean restoreBlind(Long jobId, LocalDateTime now) {
    JobPost post = lockForUpdate(jobId);
    if (post.getBlindedAt() == null || post.getStatus() == JobStatus.HIDDEN) {
      return false;
    }
    mapper.unblindPost(jobId, now);
    notificationService.notify(
        post.getPosterId(), NotificationType.JOB_UNBLINDED, jobId, null, post.getTitle());
    return true;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public JobPost lockForUpdate(Long jobId) {
    JobPost post = mapper.findPostForUpdate(jobId);
    if (post == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return post;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<JobPost> lockAvailableForUpdate(Collection<Long> ids) {
    return mapper.findAvailablePostsForUpdate(ids);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<JobPost> lockAllForUpdate(Collection<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    Set<Long> distinctIds = new TreeSet<>(ids);
    List<JobPost> posts = mapper.findPostsForUpdate(distinctIds);
    if (posts.size() != distinctIds.size()) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return posts;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public JobPost lockForShare(Long jobId) {
    JobPost post = mapper.findPostForShare(jobId);
    if (post == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return post;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public JobPost lockOwnedForUpdate(Long jobId, Long posterId) {
    JobPost post = mapper.findPostForUpdate(jobId);
    if (post == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!posterId.equals(post.getPosterId())) {
      throw new BusinessException(nonOwnerError(mapper.findViewRow(jobId), posterId));
    }
    return post;
  }

  private ErrorCode nonOwnerError(JobViewRow row, Long posterId) {
    return row != null && viewable(row, new Viewer(posterId, false))
        ? ErrorCode.FORBIDDEN
        : ErrorCode.NOT_FOUND;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<LocalDate> findFullDates(JobPost job, Collection<LocalDate> dates) {
    return mapper.findFullDates(job.getId(), job.getHeadcount(), dates);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void increaseAccepted(JobPost job, Collection<LocalDate> dates) {
    mapper.addAccepted(job.getId(), dates, 1);
    if (!mapper.existsVacantDate(job.getId(), job.getHeadcount())) {
      LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
      mapper.updateStatus(job.getId(), JobStatus.CLOSED, now);
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void decreaseAccepted(JobPost job, Collection<LocalDate> dates, LocalDate today) {
    decreaseAcceptedByDate(
        job, dates.stream().collect(Collectors.toMap(Function.identity(), date -> 1L)), today);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void decreaseAcceptedByDate(
      JobPost job, Map<LocalDate, Long> countByDate, LocalDate today) {
    Map<Long, List<LocalDate>> datesByCount =
        countByDate.keySet().stream().sorted().collect(Collectors.groupingBy(countByDate::get));
    datesByCount.forEach(
        (count, dates) -> mapper.addAccepted(job.getId(), dates, -count.intValue()));
    if (job.getStatus() == JobStatus.CLOSED && today.isBefore(job.getFirstWorkDate())) {
      LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
      mapper.updateStatus(job.getId(), JobStatus.OPEN, now);
    }
  }

  @Transactional
  public JobDetail cancel(Long jobId, Long posterId, JobCancelRequest request) {
    JobPost post = lockOwnedForUpdate(jobId, posterId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    LocalDate today = now.toLocalDate();
    requireCancelable(post.getStatus(), post.getLastWorkDate(), today);
    mapper.cancelPost(jobId, request.reason(), now);
    eventPublisher.publishEvent(new JobCanceledEvent(jobId, now, request.reason(), false));
    return get(jobId, posterId, false);
  }

  private LocalDate today() {
    return LocalDate.now(clock);
  }

  private static void requireCancelable(JobStatus status, LocalDate lastWorkDate, LocalDate today) {
    boolean recruiting = status == JobStatus.OPEN || status == JobStatus.CLOSED;
    if (!recruiting || today.isAfter(lastWorkDate)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }

  @Transactional(readOnly = true)
  public List<LocalDate> workDates(Long jobId) {
    return mapper.findWorkDates(jobId);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<LocalDate> requireWorkDatesOf(Long jobId, List<LocalDate> chosen) {
    if (new HashSet<>(chosen).size() != chosen.size()) {
      throw workDatesError(JobInputRules.WORK_DATES_DUPLICATE_MESSAGE);
    }
    if (!new HashSet<>(mapper.findWorkDates(jobId)).containsAll(chosen)) {
      throw workDatesError(JobInputRules.WORK_DATES_NOT_OF_JOB_MESSAGE);
    }
    return chosen.stream().sorted().toList();
  }

  private static BusinessException workDatesError(String message) {
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError("workDates", message)));
  }

  @Transactional
  public JobDetail update(Long jobId, Long posterId, JobUpdateRequest request) {
    JobPost post = lockOwnedForUpdate(jobId, posterId);
    if (request.hasNoFields()) {
      throw new BusinessException(ErrorCode.INVALID_INPUT);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    requireEditable(post.getStatus(), jobId, request.touchesRestricted());
    if (!request.workDates().isAbsent() && mapper.existsWorkedApplication(jobId)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (request.headcount().isValue()
        && request.headcount().value() < mapper.findMaxAcceptedCount(jobId)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    List<LocalDate> workDates = null;
    if (request.workDates().isValue()) {
      workDates = validWorkDates(request.workDates().value(), now.toLocalDate());
    }
    if (request.latitude().isAbsent() != request.longitude().isAbsent()) {
      String missing = request.latitude().isAbsent() ? "latitude" : "longitude";
      throw new BusinessException(
          ErrorCode.INVALID_INPUT,
          ErrorCode.INVALID_INPUT.message(),
          List.of(new FieldError(missing, JobInputRules.REQUIRED)));
    }
    LocalTime startTime = pick(request.startTime(), post.getStartTime());
    LocalTime endTime = pick(request.endTime(), post.getEndTime());
    int restMinutes = pick(request.restMinutes(), post.getRestMinutes());
    Integer hourlyWage =
        request.dailyWage().isAbsent() ? pick(request.hourlyWage(), post.getHourlyWage()) : null;
    int dailyWage =
        validDailyWage(
            startTime,
            endTime,
            restMinutes,
            pick(request.dailyWage(), post.getDailyWage()),
            hourlyWage);
    String regionCode = pick(request.regionCode(), post.getRegionCode());
    String cropCode = pick(request.cropCode(), post.getCropCode());
    String workTypeCode = pick(request.workTypeCode(), post.getWorkTypeCode());
    requireActiveCodes(request, regionCode, cropCode, workTypeCode);
    LocalDate first = workDates == null ? post.getFirstWorkDate() : workDates.get(0);
    LocalDate last =
        workDates == null ? post.getLastWorkDate() : workDates.get(workDates.size() - 1);
    post.applyEdit(
        pick(request.title(), post.getTitle()),
        regionCode,
        cropCode,
        workTypeCode,
        pick(request.address(), post.getAddress()),
        pick(request.latitude(), post.getLatitude()),
        pick(request.longitude(), post.getLongitude()),
        startTime,
        endTime,
        restMinutes,
        pick(request.headcount(), post.getHeadcount()),
        dailyWage,
        hourlyWage,
        pick(request.description(), post.getDescription()),
        pick(request.workDetail(), post.getWorkDetail()),
        first,
        last,
        now);
    mapper.updatePost(post);
    if (workDates != null) {
      mapper.deleteWorkDates(jobId);
      mapper.insertWorkDates(jobId, workDates);
    }
    return get(jobId, posterId, false);
  }

  private void requireActiveCodes(
      JobUpdateRequest request, String regionCode, String cropCode, String workTypeCode) {
    if (!request.regionCode().isAbsent()) {
      commonCodeService.requireActive("REGION", regionCode, "regionCode");
    }
    if (!request.cropCode().isAbsent()) {
      commonCodeService.requireActive("CROP", cropCode, "cropCode");
    }
    if (!request.workTypeCode().isAbsent()) {
      commonCodeService.requireActive("WORK_TYPE", workTypeCode, "workTypeCode");
    }
  }

  private static <T> T pick(PatchField<T> field, T current) {
    return field.isAbsent() ? current : field.value();
  }

  private void requirePhotoQuota(Long posterId, long incomingBytes) {
    if (mapper.sumFileBytesByPoster(posterId) + incomingBytes
        > JobInputRules.PHOTO_BYTES_PER_MEMBER_MAX) {
      throw new BusinessException(ErrorCode.PHOTO_QUOTA);
    }
  }

  @Transactional(readOnly = true)
  public void precheckAddFile(Long jobId, Long posterId, long incomingBytes) {
    JobViewRow row = mapper.findViewRow(jobId);
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!posterId.equals(row.posterId())) {
      throw new BusinessException(nonOwnerError(row, posterId));
    }
    requireEditable(row.status(), jobId, false);
    if (mapper.countFiles(jobId) >= JobInputRules.PHOTOS_MAX) {
      throw new BusinessException(ErrorCode.FILE_INVALID);
    }
    requirePhotoQuota(posterId, incomingBytes);
  }

  @Transactional
  public JobFileItem addFile(Long jobId, Long posterId, ValidatedFile file) {
    JobPost post = lockOwnedForUpdate(jobId, posterId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    requireEditable(post.getStatus(), jobId, false);
    if (mapper.countFiles(jobId) >= JobInputRules.PHOTOS_MAX) {
      throw new BusinessException(ErrorCode.FILE_INVALID);
    }
    requirePhotoQuota(posterId, file.sizeBytes());
    StoredFile stored = fileStorage.store(file);
    deleteStoredFileUnlessCommitted(stored.storedName());
    JobPostFile row = JobPostFile.of(jobId, stored, now);
    mapper.insertFile(row);
    if (!file.hasThumbnail()) {
      log.info("썸네일 없이 저장했습니다. fileId={}", row.getId());
    }
    return new JobFileItem(
        row.getId(), stored.originalName(), stored.contentType(), stored.sizeBytes());
  }

  @Transactional
  public void deleteFile(Long jobId, Long fileId, Long posterId) {
    JobPost post = lockOwnedForUpdate(jobId, posterId);
    JobFileRow file = mapper.findFileOfJob(jobId, fileId);
    if (file == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    requireEditable(post.getStatus(), jobId, false);
    mapper.deleteFile(fileId);
    eventPublisher.publishEvent(new JobFilesDeletedEvent(List.of(file.storedName())));
  }

  @Transactional
  public void delete(Long jobId, Long posterId) {
    JobPost post = lockOwnedForUpdate(jobId, posterId);
    if (!post.getStatus().isEditable()
        || activityChecker.hasAnyApplication(jobId)
        || reportChecker.hasReport(jobId)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (offerChecker.hasOfferedOffer(jobId)) {
      throw new BusinessException(ErrorCode.INVALID_STATE, OFFERED_DELETE_MESSAGE);
    }
    List<String> storedNames = mapper.findStoredNames(jobId);
    mapper.deletePost(jobId);
    eventPublisher.publishEvent(new JobFilesDeletedEvent(storedNames));
  }

  public JobFileContent openFile(Long fileId, Long viewerId, boolean admin) {
    JobFileViewRow file = viewableFile(fileId, new Viewer(viewerId, admin));
    return openContent(file, fileStorage.load(file.storedName()));
  }

  public JobFileContent openThumbnail(Long fileId, Long viewerId, boolean admin) {
    JobFileViewRow file = viewableFile(fileId, new Viewer(viewerId, admin));
    return openContent(file, fileStorage.loadThumbnail(file.storedName()));
  }

  private JobFileViewRow viewableFile(Long fileId, Viewer viewer) {
    JobFileViewRow file = mapper.findFileViewRow(fileId);
    if (file == null || !viewable(file, viewer)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return file;
  }

  private JobFileContent openContent(JobFileViewRow file, Resource resource) {
    try {
      long length = resource.contentLength();
      InputStream stream = resource.getInputStream();
      String etag = "\"" + file.id() + "-" + length + "\"";
      return new JobFileContent(
          new InputStreamResource(stream), resource.getFilename(), file.contentType(), etag);
    } catch (NoSuchFileException | FileNotFoundException e) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private void requireEditable(JobStatus current, Long jobId, boolean restrictedItemChanged) {
    if (!current.isEditable()) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (!restrictedItemChanged) return;
    boolean activeApplication = activityChecker.hasActiveApplication(jobId);
    if (activeApplication || offerChecker.hasOfferedOffer(jobId)) {
      throw activeApplication
          ? new BusinessException(ErrorCode.INVALID_STATE)
          : new BusinessException(ErrorCode.INVALID_STATE, OFFERED_EDIT_MESSAGE);
    }
  }

  private void deleteStoredFileUnlessCommitted(String storedName) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            if (status == STATUS_UNKNOWN) {
              log.warn("커밋 여부를 알 수 없어 사진 파일을 지우지 않았습니다. storedName={}", storedName);
              return;
            }
            if (status == STATUS_COMMITTED) {
              return;
            }
            try {
              fileStorage.delete(storedName);
            } catch (RuntimeException e) {
              log.warn("롤백된 사진 파일을 지우지 못했습니다. storedName={}", storedName, e);
            }
          }
        });
  }

  private boolean viewable(JobViewRow row, Viewer viewer) {
    return viewable(
        row.id(), row.posterId(), row.status(), row.posterStatus(), row.blindedAt(), viewer);
  }

  private boolean viewable(JobFileViewRow row, Viewer viewer) {
    return viewable(
        row.jobPostId(),
        row.posterId(),
        row.jobStatus(),
        row.posterStatus(),
        row.blindedAt(),
        viewer);
  }

  private boolean viewable(
      Long jobId,
      Long posterId,
      JobStatus status,
      MemberStatus posterStatus,
      LocalDateTime blindedAt,
      Viewer viewer) {
    if (viewer.admin() || viewer.isMember(posterId)) {
      return true;
    }
    if (status == JobStatus.HIDDEN || posterStatus != MemberStatus.ACTIVE) {
      return false;
    }
    return blindedAt == null
        || (viewer.memberId() != null && mapper.existsBlindedAccess(jobId, viewer.memberId()));
  }

  private void requireActivePoster(Long posterId) {
    memberService.lockForShare(List.of(posterId), posterId);
  }

  private List<LocalDate> validWorkDates(List<LocalDate> requested, LocalDate today) {
    List<LocalDate> dates = requested == null ? List.of() : requested;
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
    return invalidField("workDates", message);
  }

  private static int validDailyWage(
      LocalTime startTime,
      LocalTime endTime,
      int restMinutes,
      Integer dailyWage,
      Integer hourlyWage) {
    if (endTime == null) {
      if (hourlyWage != null) {
        throw invalidField("endTime", JobInputRules.REQUIRED);
      }
      return dailyWage;
    }
    if (!endTime.isAfter(startTime)) {
      throw invalidField("endTime", JobInputRules.END_TIME_MESSAGE);
    }
    int workMinutes = JobPay.workMinutes(startTime, endTime, restMinutes);
    if (workMinutes <= 0) {
      throw invalidField("restMinutes", JobInputRules.REST_TOO_LONG_MESSAGE);
    }
    if (hourlyWage == null) {
      return dailyWage;
    }
    int computed = JobPay.dailyWage(hourlyWage, workMinutes);
    if (computed < JobInputRules.DAILY_WAGE_MIN || computed > JobInputRules.DAILY_WAGE_MAX) {
      throw invalidField("hourlyWage", JobInputRules.HOURLY_WAGE_DAILY_RANGE_MESSAGE);
    }
    return computed;
  }

  private static BusinessException invalidField(String field, String message) {
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError(field, message)));
  }
}
