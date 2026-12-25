package com.farmlink.application.service;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.NewSchedule;
import com.farmlink.application.domain.WaitingApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.common.sql.LockedRows;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApplicationBackfillService {

  private final ApplicationMapper mapper;
  private final JobService jobService;
  private final MemberService memberService;
  private final NotificationService notificationService;

  public ApplicationBackfillService(
      ApplicationMapper mapper,
      JobService jobService,
      MemberService memberService,
      NotificationService notificationService) {
    this.mapper = mapper;
    this.jobService = jobService;
    this.memberService = memberService;
    this.notificationService = notificationService;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<WaitingApplication> findWaiting(Long jobId, Collection<LocalDate> freedDates) {
    return mapper.findWaiting(jobId, freedDates);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int acceptWaiting(
      JobPost lockedJob,
      List<WaitingApplication> waiting,
      LocalDate today,
      LocalDateTime acceptedAt) {
    if (!today.isBefore(lockedJob.getFirstWorkDate())) {
      return 0;
    }
    int accepted = 0;
    for (WaitingApplication candidate : waiting) {
      if (acceptOne(lockedJob, candidate, acceptedAt)) {
        accepted++;
      }
    }
    if (accepted > 0) {
      notificationService.notify(
          lockedJob.getPosterId(),
          NotificationType.BACKFILL_ACCEPTED_TO_POSTER,
          lockedJob.getId(),
          null,
          lockedJob.getTitle(),
          Map.of("count", String.valueOf(accepted)));
    }
    return accepted;
  }

  private boolean acceptOne(JobPost job, WaitingApplication candidate, LocalDateTime acceptedAt) {
    if (!isActive(candidate.applicantId())
        || mapper.findByIdForUpdate(candidate.id()).getStatus() != ApplicationStatus.APPLIED) {
      return false;
    }
    List<LocalDate> workDates = mapper.findWorkDates(candidate.id());
    if (!jobService.findFullDates(job, workDates).isEmpty()) {
      return false;
    }
    try {
      mapper.insertSchedules(
          candidate.id(), candidate.applicantId(), NewSchedule.forDates(workDates));
    } catch (DuplicateKeyException e) {
      return false;
    }
    LockedRows.requireOne(mapper.accept(candidate.id(), acceptedAt));
    jobService.increaseAccepted(job, workDates);
    notificationService.notify(
        candidate.applicantId(),
        NotificationType.BACKFILL_ACCEPTED_TO_WORKER,
        job.getId(),
        candidate.id(),
        job.getTitle());
    return true;
  }

  private boolean isActive(Long memberId) {
    return memberService.lockMixed(List.of(), List.of(memberId)).stream()
        .anyMatch(lock -> lock.status() == MemberStatus.ACTIVE);
  }
}
