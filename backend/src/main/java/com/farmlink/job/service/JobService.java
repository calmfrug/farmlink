package com.farmlink.job.service;

import com.farmlink.common.code.service.CommonCodeService;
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
import com.farmlink.job.domain.JobCanceledEvent;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobFileRow;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobPostFile;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobSummaryRow;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.JobCancelRequest;
import com.farmlink.job.dto.JobCreateRequest;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.dto.JobFileContent;
import com.farmlink.job.dto.JobFileItem;
import com.farmlink.job.dto.JobInputRules;
import com.farmlink.job.dto.JobSearchRequest;
import com.farmlink.job.dto.JobSummary;
import com.farmlink.job.dto.JobUpdateRequest;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.NoSuchFileException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

@Service
public class JobService {

  private static final Logger log = LoggerFactory.getLogger(JobService.class);
  private static final String OFFERED_EDIT_MESSAGE = "응답을 기다리는 제안이 있어서 설명과 사진만 고칠 수 있어요.";
  private static final String OFFERED_DELETE_MESSAGE = "응답을 기다리는 제안이 있어서 삭제할 수 없어요. 제안을 철회해 주세요.";

  private final JobMapper mapper;
  private final MemberService memberService;
  private final CommonCodeService commonCodeService;
  private final JobDetailConverter converter;
  private final ApplicationActivityChecker activityChecker;
  private final OfferActivityChecker offerChecker;
  private final FileStorage fileStorage;
  private final ApplicationEventPublisher eventPublisher;
  private final NotificationService notificationService;
  private final Clock clock;

  public JobService(
      JobMapper mapper,
      MemberService memberService,
      CommonCodeService commonCodeService,
      JobDetailConverter converter,
      ObjectProvider<ApplicationActivityChecker> activityChecker,
      ObjectProvider<OfferActivityChecker> offerChecker,
      FileStorage fileStorage,
      ApplicationEventPublisher eventPublisher,
      NotificationService notificationService,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.commonCodeService = commonCodeService;
    this.converter = converter;
    this.activityChecker = activityChecker.getIfAvailable(NoApplicationActivityChecker::new);
    this.offerChecker = offerChecker.getIfAvailable(NoOfferActivityChecker::new);
    this.fileStorage = fileStorage;
    this.eventPublisher = eventPublisher;
    this.notificationService = notificationService;
    this.clock = clock;
  }

  @Transactional
  public JobDetail create(Long posterId, JobCreateRequest request) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    List<LocalDate> workDates = validWorkDates(request.workDates(), now.toLocalDate());
    commonCodeService.requireActive("REGION", request.regionCode(), "regionCode");
    commonCodeService.requireActive("CROP", request.cropCode(), "cropCode");
    commonCodeService.requireActive("WORK_TYPE", request.workTypeCode(), "workTypeCode");
    requireActivePoster(posterId);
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
    return converter.toPosterView(mapper.findDetailRow(post.getId(), today()), workDates);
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
    List<LocalDate> workDates = mapper.findWorkDates(view.id());
    if (row == null || workDates.isEmpty()) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    boolean ownerOrAdmin = admin || viewer.isMember(view.posterId());
    Long applicantId = viewerId != null && !admin ? viewerId : null;
    return converter.toDetail(
        row, workDates, mapper.findFiles(view.id()), ownerOrAdmin, applicantId);
  }

  @Transactional(readOnly = true)
  public PageResponse<JobSummary> listMine(Long posterId, JobStatus status, PageRequest page) {
    List<JobSummaryRow> rows =
        mapper.findMine(posterId, status, today(), page.size(), page.offset());
    List<Long> jobIds = rows.stream().map(JobSummaryRow::id).toList();
    Set<Long> jobIdsWithApplication =
        new HashSet<>(activityChecker.jobIdsWithAnyApplication(jobIds));
    jobIdsWithApplication.addAll(offerChecker.jobIdsWithOfferedOffer(jobIds));
    List<JobSummary> content =
        rows.stream().map(row -> converter.toMineSummary(row, jobIdsWithApplication)).toList();
    return PageResponse.of(content, page, mapper.countMine(posterId, status));
  }

  @Transactional(readOnly = true)
  public PageResponse<JobSummary> search(
      JobSearchRequest request, Long viewerId, PageRequest page) {
    String likeKeyword = request.keyword() == null ? null : escapeLike(request.keyword());
    String searchType = request.searchType().name();
    List<JobSummary> content =
        mapper
            .search(
                likeKeyword,
                searchType,
                request.regionCode(),
                request.cropCode(),
                request.workTypeCode(),
                request.dateFrom(),
                request.dateTo(),
                request.minWage(),
                viewerId,
                request.sort().orderBy(),
                today(),
                page.size(),
                page.offset())
            .stream()
            .map(converter::toSearchSummary)
            .toList();
    long total =
        mapper.countSearch(
            likeKeyword,
            searchType,
            request.regionCode(),
            request.cropCode(),
            request.workTypeCode(),
            request.dateFrom(),
            request.dateTo(),
            request.minWage(),
            viewerId);
    return PageResponse.of(content, page, total);
  }

  @Transactional(readOnly = true)
  public PageResponse<JobSummary> listForAdmin(JobStatus status, String keyword, PageRequest page) {
    String stripped = keyword == null ? "" : keyword.strip();
    String likeKeyword = stripped.isEmpty() ? null : escapeLike(stripped);
    List<JobSummary> content =
        mapper.findForAdmin(status, likeKeyword, today(), page.size(), page.offset()).stream()
            .map(converter::toSearchSummary)
            .toList();
    return PageResponse.of(content, page, mapper.countForAdmin(status, likeKeyword));
  }

  @Transactional
  public JobDetail approve(Long jobId, Long adminId) {
    JobView job = lockPending(jobId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (!now.toLocalDate().isBefore(job.firstWorkDate())) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    mapper.updateStatus(jobId, JobStatus.OPEN, null, now);
    notificationService.notify(
        job.posterId(), NotificationType.JOB_APPROVED, jobId, null, mapper.findTitle(jobId));
    return get(jobId, adminId, true);
  }

  @Transactional
  public JobDetail reject(Long jobId, ReasonRequest request, Long adminId) {
    JobView job = lockPending(jobId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    mapper.updateStatus(jobId, JobStatus.REJECTED, request.reason(), now);
    notificationService.notify(
        job.posterId(), NotificationType.JOB_REJECTED, jobId, null, mapper.findTitle(jobId));
    return get(jobId, adminId, true);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int closeExpired(LocalDate targetDate) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    int closed = 0;
    for (Long jobId : mapper.findExpiredOpenIds(targetDate)) {
      JobPost post = mapper.findPostForUpdate(jobId);
      if (post != null
          && post.getStatus() == JobStatus.OPEN
          && !post.getFirstWorkDate().isAfter(targetDate)) {
        mapper.close(jobId, now);
        closed++;
      }
    }
    return closed;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int completeFinished(LocalDate targetDate) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    int completed = 0;
    for (Long jobId : mapper.findFinishedClosedIds(targetDate)) {
      JobPost post = mapper.findPostForUpdate(jobId);
      if (post != null
          && post.getStatus() == JobStatus.CLOSED
          && !post.getLastWorkDate().isAfter(targetDate)
          && !mapper.existsAcceptedApplication(jobId)) {
        mapper.complete(jobId, now);
        completed++;
      }
    }
    return completed;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<Long> idsOfStartedRecruiting(LocalDate targetDate) {
    return mapper.findStartedRecruitingIds(targetDate);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<Long> idsOfPoster(Long posterId) {
    return mapper.findIdsByPoster(posterId);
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
      boolean visible = viewable(mapper.findViewRow(jobId), new Viewer(posterId, false));
      throw new BusinessException(visible ? ErrorCode.FORBIDDEN : ErrorCode.NOT_FOUND);
    }
    return post;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void increaseAccepted(JobPost job) {
    int accepted = job.getAcceptedCount() + 1;
    JobStatus status = accepted >= job.getHeadcount() ? JobStatus.CLOSED : job.getStatus();
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    mapper.updateAccepted(job.getId(), accepted, status, now);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void decreaseAccepted(JobPost job, LocalDate today) {
    boolean reopen = job.getStatus() == JobStatus.CLOSED && today.isBefore(job.getFirstWorkDate());
    JobStatus status = reopen ? JobStatus.OPEN : job.getStatus();
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    mapper.updateAccepted(job.getId(), job.getAcceptedCount() - 1, status, now);
  }

  @Transactional
  public JobDetail cancel(Long jobId, Long posterId, JobCancelRequest request) {
    JobPost post = lockOwnedForUpdate(jobId, posterId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    LocalDate today = now.toLocalDate();
    requireCancelable(post, today);
    mapper.cancelPost(jobId, request.reason(), now);
    eventPublisher.publishEvent(new JobCanceledEvent(jobId, now, request.reason()));
    return get(jobId, posterId, false);
  }

  private LocalDate today() {
    return LocalDate.now(clock);
  }

  private static void requireCancelable(JobPost post, LocalDate today) {
    JobStatus status = post.getStatus();
    boolean cancelable =
        status == JobStatus.PENDING
            || ((status == JobStatus.OPEN || status == JobStatus.CLOSED)
                && !today.isAfter(post.getLastWorkDate()));
    if (!cancelable) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }

  @Transactional(readOnly = true)
  public List<LocalDate> workDates(Long jobId) {
    return mapper.findWorkDates(jobId);
  }

  @Transactional
  public JobDetail update(Long jobId, Long posterId, JobUpdateRequest request) {
    JobPost post = lockOwnedForUpdate(jobId, posterId);
    if (request.hasNoFields()) {
      throw new BusinessException(ErrorCode.INVALID_INPUT);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    JobStatus next = statusAfterEdit(post.getStatus(), jobId, request.touchesRestricted());
    boolean reapproval = next == JobStatus.PENDING;
    if (reapproval) {
      requireActivePoster(posterId);
    }
    List<LocalDate> workDates = null;
    if (request.workDates().isValue()) {
      workDates = validWorkDates(request.workDates().value(), now.toLocalDate());
    }
    LocalTime startTime = pick(request.startTime(), post.getStartTime());
    LocalTime endTime = pick(request.endTime(), post.getEndTime());
    if (!startTime.isBefore(endTime)) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT,
          ErrorCode.INVALID_INPUT.message(),
          List.of(new FieldError("endTime", JobInputRules.END_TIME_MESSAGE)));
    }
    String regionCode = pick(request.regionCode(), post.getRegionCode());
    String cropCode = pick(request.cropCode(), post.getCropCode());
    String workTypeCode = pick(request.workTypeCode(), post.getWorkTypeCode());
    requireActiveCodes(request, regionCode, cropCode, workTypeCode);
    if (workDates == null && reapproval) {
      validWorkDates(mapper.findWorkDates(jobId), now.toLocalDate());
    }
    LocalDate first = workDates == null ? post.getFirstWorkDate() : workDates.get(0);
    LocalDate last =
        workDates == null ? post.getLastWorkDate() : workDates.get(workDates.size() - 1);
    post.applyEdit(
        pick(request.title(), post.getTitle()),
        regionCode,
        cropCode,
        workTypeCode,
        pick(request.address(), post.getAddress()),
        startTime,
        endTime,
        pick(request.headcount(), post.getHeadcount()),
        pick(request.dailyWage(), post.getDailyWage()),
        pick(request.description(), post.getDescription()),
        first,
        last,
        next,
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

  @Transactional
  public JobFileItem addFile(Long jobId, Long posterId, MultipartFile file) {
    JobPost post = lockOwnedForUpdate(jobId, posterId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    JobStatus next = statusAfterEdit(post.getStatus(), jobId, false);
    requireReapprovable(next, jobId, posterId, now.toLocalDate());
    if (mapper.countFiles(jobId) >= JobInputRules.PHOTOS_MAX) {
      throw new BusinessException(ErrorCode.FILE_INVALID);
    }
    StoredFile stored = fileStorage.store(fileStorage.validate(file));
    deleteStoredFileUnlessCommitted(stored.storedName());
    JobPostFile row = JobPostFile.of(jobId, stored, now);
    mapper.insertFile(row);
    mapper.updateStatus(jobId, next, null, now);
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
    JobStatus next = statusAfterEdit(post.getStatus(), jobId, false);
    requireReapprovable(next, jobId, posterId, now.toLocalDate());
    mapper.deleteFile(fileId);
    mapper.updateStatus(jobId, next, null, now);
    eventPublisher.publishEvent(new JobFilesDeletedEvent(List.of(file.storedName())));
  }

  @Transactional
  public void delete(Long jobId, Long posterId) {
    JobPost post = lockOwnedForUpdate(jobId, posterId);
    if (!post.getStatus().isEditable() || activityChecker.hasAnyApplication(jobId)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (offerChecker.hasOfferedOffer(jobId)) {
      throw new BusinessException(ErrorCode.INVALID_STATE, OFFERED_DELETE_MESSAGE);
    }
    List<String> storedNames = mapper.findStoredNames(jobId);
    mapper.deletePost(jobId);
    eventPublisher.publishEvent(new JobFilesDeletedEvent(storedNames));
  }

  @Transactional(readOnly = true)
  public JobFileContent openFile(Long fileId, Long viewerId, boolean admin) {
    JobFileRow file = mapper.findFileRow(fileId);
    if (file == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    requireViewable(file.jobPostId(), new Viewer(viewerId, admin));
    return new JobFileContent(openStream(fileStorage.load(file.storedName())), file.contentType());
  }

  private Resource openStream(Resource resource) {
    try {
      return new InputStreamResource(resource.getInputStream());
    } catch (NoSuchFileException | FileNotFoundException e) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private JobStatus statusAfterEdit(JobStatus current, Long jobId, boolean restrictedItemChanged) {
    if (!current.isEditable()) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (current == JobStatus.OPEN) {
      boolean activeApplication = activityChecker.hasActiveApplication(jobId);
      if (activeApplication || offerChecker.hasOfferedOffer(jobId)) {
        if (restrictedItemChanged) {
          throw activeApplication
              ? new BusinessException(ErrorCode.INVALID_STATE)
              : new BusinessException(ErrorCode.INVALID_STATE, OFFERED_EDIT_MESSAGE);
        }
        return JobStatus.OPEN;
      }
    }
    return JobStatus.PENDING;
  }

  private void requireReapprovable(JobStatus next, Long jobId, Long posterId, LocalDate today) {
    if (next != JobStatus.PENDING) {
      return;
    }
    requireActivePoster(posterId);
    validWorkDates(mapper.findWorkDates(jobId), today);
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

  private JobView lockPending(Long jobId) {
    JobView job = mapper.findForUpdate(jobId);
    if (job == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (job.status() != JobStatus.PENDING) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    return job;
  }

  private static String escapeLike(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  private static boolean viewable(JobViewRow row, Viewer viewer) {
    if (viewer.admin() || viewer.isMember(row.posterId())) {
      return true;
    }
    boolean publicStatus = row.status() != JobStatus.PENDING && row.status() != JobStatus.REJECTED;
    return publicStatus && row.posterStatus() == MemberStatus.ACTIVE;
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
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError("workDates", message)));
  }
}
