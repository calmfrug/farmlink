package com.farmlink.application.service;

import com.farmlink.application.domain.ApplicationRow;
import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.block.NoMemberBlockPolicy;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApplicationService {

  private final ApplicationMapper mapper;
  private final JobService jobService;
  private final MemberService memberService;
  private final MemberBlockPolicy blockPolicy;
  private final ApplicationItemConverter converter;
  private final Clock clock;

  public ApplicationService(
      ApplicationMapper mapper,
      JobService jobService,
      MemberService memberService,
      ObjectProvider<MemberBlockPolicy> blockPolicy,
      ApplicationItemConverter converter,
      Clock clock) {
    this.mapper = mapper;
    this.jobService = jobService;
    this.memberService = memberService;
    this.blockPolicy = blockPolicy.getIfAvailable(NoMemberBlockPolicy::new);
    this.converter = converter;
    this.clock = clock;
  }

  @Transactional
  public ApplicationItem apply(Long jobId, Long workerId) {
    JobPost job = jobService.lockForUpdate(jobId);
    List<MemberLock> locks = memberService.lockForShare(List.of(workerId, job.getPosterId()));
    jobService.requireViewable(jobId, new Viewer(workerId, false));
    requireActive(workerId, locks);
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
    JobApplication application = JobApplication.apply(jobId, workerId, now);
    mapper.insert(application);
    return converter.toWorkerItem(mapper.findRowById(application.getId()));
  }

  @Transactional(readOnly = true)
  public ApplicationItem get(Long applicationId, Long actorId) {
    ApplicationRow row = mapper.findRowById(applicationId);
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (actorId.equals(row.applicantId())) {
      return converter.toWorkerItem(row);
    }
    if (actorId.equals(row.posterId())) {
      return converter.toPosterItem(row);
    }
    throw notParty(row.jobId(), actorId);
  }

  @Transactional
  public ApplicationItem cancel(Long applicationId, Long actorId, String reason) {
    JobApplication found = mapper.findById(applicationId);
    if (found == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockForUpdate(found.getJobPostId());
    canceledBy(found, job, actorId);
    memberService.lockForShare(List.of(found.getApplicantId(), job.getPosterId()));
    JobApplication application = mapper.findByIdForUpdate(applicationId);
    CanceledBy canceledBy = canceledBy(application, job, actorId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (application.getStatus() == ApplicationStatus.ACCEPTED) {
      if (now.toLocalDate().isAfter(job.getLastWorkDate())) {
        throw new BusinessException(ErrorCode.INVALID_STATE);
      }
      cancelAccepted(application, job, canceledBy, reason, now);
    } else if (application.getStatus() == ApplicationStatus.APPLIED) {
      mapper.cancel(applicationId, canceledBy, now, reason);
    } else {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    ApplicationRow row = mapper.findRowById(applicationId);
    return canceledBy == CanceledBy.APPLICANT
        ? converter.toWorkerItem(row)
        : converter.toPosterItem(row);
  }

  private void cancelAccepted(
      JobApplication application,
      JobPost job,
      CanceledBy canceledBy,
      String reason,
      LocalDateTime now) {
    LocalDate today = now.toLocalDate();
    Long applicationId = application.getId();
    mapper.lockPendingScheduleIds(applicationId);
    mapper.attendPendingBefore(applicationId, today, now);
    mapper.deletePendingFrom(applicationId, today);
    mapper.cancel(applicationId, canceledBy, now, reason);
    jobService.decreaseAccepted(job, today);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void cancelAllByJob(Long jobId, LocalDate today, String reason) {
    JobPost job = jobService.lockForUpdate(jobId);
    List<JobApplication> targets = mapper.findActiveByJob(jobId);
    Set<Long> memberIds = new TreeSet<>();
    memberIds.add(job.getPosterId());
    targets.stream()
        .filter(a -> a.getStatus() == ApplicationStatus.ACCEPTED)
        .forEach(a -> memberIds.add(a.getApplicantId()));
    memberService.lockForShare(memberIds);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    for (JobApplication application : targets) {
      if (application.getStatus() == ApplicationStatus.ACCEPTED) {
        cancelAccepted(
            application, jobService.lockForUpdate(jobId), CanceledBy.POSTER, reason, now);
      } else {
        mapper.cancel(application.getId(), CanceledBy.POSTER, now, reason);
      }
    }
  }

  @Transactional
  public ApplicationItem reject(Long applicationId, Long posterId, String reason) {
    JobApplication found = mapper.findById(applicationId);
    if (found == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    jobService.lockOwnedForUpdate(found.getJobPostId(), posterId);
    JobApplication application = mapper.findByIdForUpdate(applicationId);
    if (application.getStatus() != ApplicationStatus.APPLIED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    mapper.reject(applicationId, now, reason);
    return converter.toPosterItem(mapper.findRowById(applicationId));
  }

  @Transactional
  public ApplicationItem accept(Long applicationId, Long posterId) {
    JobApplication found = mapper.findById(applicationId);
    if (found == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    JobPost job = jobService.lockOwnedForUpdate(found.getJobPostId(), posterId);
    List<MemberLock> locks =
        memberService.lockForShare(List.of(found.getApplicantId(), job.getPosterId()));
    JobApplication application = mapper.findByIdForUpdate(applicationId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    requireAcceptable(job, application, locks, now.toLocalDate());
    insertSchedules(applicationId, application.getApplicantId(), job);
    mapper.accept(applicationId, now);
    jobService.increaseAccepted(job);
    return converter.toPosterItem(mapper.findRowById(applicationId));
  }

  private void insertSchedules(Long applicationId, Long workerId, JobPost job) {
    try {
      mapper.insertSchedules(applicationId, workerId, jobService.workDates(job.getId()));
    } catch (DuplicateKeyException e) {
      throw new BusinessException(ErrorCode.SCHEDULE_CONFLICT);
    }
  }

  private static void requireAcceptable(
      JobPost job, JobApplication application, List<MemberLock> locks, LocalDate today) {
    if (job.getStatus() != JobStatus.OPEN && job.getStatus() != JobStatus.CLOSED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (!today.isBefore(job.getFirstWorkDate())) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (job.getAcceptedCount() >= job.getHeadcount()) {
      throw new BusinessException(ErrorCode.HEADCOUNT_FULL);
    }
    if (job.getStatus() == JobStatus.CLOSED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (application.getStatus() != ApplicationStatus.APPLIED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    requireActive(application.getApplicantId(), locks);
  }

  @Transactional(readOnly = true)
  public PageResponse<ApplicationItem> listMine(
      Long workerId, ApplicationStatus status, PageRequest page) {
    List<ApplicationItem> content =
        mapper.findMineRows(workerId, status, page.size(), page.offset()).stream()
            .map(converter::toWorkerItem)
            .toList();
    return PageResponse.of(content, page, mapper.countMine(workerId, status));
  }

  @Transactional(readOnly = true)
  public PageResponse<ApplicationItem> listByJob(
      Long jobId, Long posterId, ApplicationStatus status, PageRequest page) {
    JobView job = jobService.requireViewable(jobId, new Viewer(posterId, false));
    if (!posterId.equals(job.posterId())) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    List<ApplicationItem> content =
        mapper.findByJobRows(jobId, status, page.size(), page.offset()).stream()
            .map(converter::toPosterItem)
            .toList();
    return PageResponse.of(content, page, mapper.countByJob(jobId, status));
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

  private static void requireActive(Long memberId, List<MemberLock> locks) {
    boolean active =
        locks.stream().anyMatch(l -> l.id().equals(memberId) && l.status() == MemberStatus.ACTIVE);
    if (!active) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }
}
