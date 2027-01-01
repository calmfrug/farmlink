package com.farmlink.application.service;

import com.farmlink.application.domain.ApplicationDateRow;
import com.farmlink.application.domain.NewSchedule;
import com.farmlink.application.domain.WaitingApplication;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.common.sql.LockedRows;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.service.JobService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApplicationBackfillService {

  private final ApplicationMapper mapper;
  private final JobService jobService;
  private final NotificationService notificationService;

  public ApplicationBackfillService(
      ApplicationMapper mapper, JobService jobService, NotificationService notificationService) {
    this.mapper = mapper;
    this.jobService = jobService;
    this.notificationService = notificationService;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<WaitingApplication> findWaiting(Long jobId, Collection<LocalDate> freedDates) {
    return mapper.findWaiting(jobId, freedDates);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<WaitingApplication> findAhead(
      JobPost lockedJob, List<LocalDate> freedDates, List<WaitingApplication> waiting) {
    if (waiting.isEmpty()) {
      return waiting;
    }
    List<Long> ids = waiting.stream().map(WaitingApplication::id).toList();
    Set<Long> unfitIds = new HashSet<>(mapper.findIdsWithScheduleConflict(ids));
    unfitIds.addAll(mapper.findIdsOfInactiveApplicant(ids));
    Map<Long, List<LocalDate>> workDatesById = findWorkDates(ids);
    Set<LocalDate> dates = new TreeSet<>(freedDates);
    workDatesById.values().forEach(dates::addAll);
    Set<LocalDate> fullDates = new HashSet<>(jobService.findFullDates(lockedJob, dates));
    freedDates.forEach(fullDates::remove);
    for (int i = 0; i < waiting.size(); i++) {
      Long id = waiting.get(i).id();
      List<LocalDate> workDates = workDatesById.get(id);
      if (!unfitIds.contains(id) && Collections.disjoint(fullDates, workDates)) {
        workDates.stream().filter(freedDates::contains).forEach(fullDates::add);
        if (fullDates.containsAll(freedDates)) {
          return waiting.subList(0, i + 1);
        }
      }
    }
    return waiting;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int acceptWaiting(
      JobPost lockedJob,
      List<LocalDate> freedDates,
      List<WaitingApplication> lockedWaiting,
      boolean moreWaiting,
      LocalDate today,
      LocalDateTime acceptedAt) {
    if (!today.isBefore(lockedJob.getFirstWorkDate())) {
      return 0;
    }
    if (lockedWaiting.isEmpty()) {
      if (moreWaiting) {
        throw new BackfillShortException();
      }
      return 0;
    }
    List<Long> ids = lockedWaiting.stream().map(WaitingApplication::id).toList();
    Set<Long> conflictedIds = Set.copyOf(mapper.findIdsWithScheduleConflict(ids));
    Map<Long, List<LocalDate>> workDatesById = findWorkDates(ids);
    Set<LocalDate> dates = new TreeSet<>(freedDates);
    workDatesById.values().forEach(dates::addAll);
    List<LocalDate> fullDates = jobService.findFullDates(lockedJob, dates);
    int accepted = 0;
    for (WaitingApplication candidate : lockedWaiting) {
      if (fullDates.containsAll(freedDates)) {
        break;
      }
      List<LocalDate> workDates = workDatesById.get(candidate.id());
      if (!conflictedIds.contains(candidate.id())
          && Collections.disjoint(fullDates, workDates)
          && acceptOne(lockedJob, candidate, workDates, acceptedAt)) {
        accepted++;
        fullDates = jobService.findFullDates(lockedJob, dates);
      }
    }
    if (moreWaiting && !fullDates.containsAll(freedDates)) {
      throw new BackfillShortException();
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

  private Map<Long, List<LocalDate>> findWorkDates(List<Long> applicationIds) {
    return mapper.findDatesByApplications(applicationIds).stream()
        .collect(
            Collectors.groupingBy(
                ApplicationDateRow::applicationId,
                Collectors.mapping(ApplicationDateRow::workDate, Collectors.toList())));
  }

  private boolean acceptOne(
      JobPost job,
      WaitingApplication candidate,
      List<LocalDate> workDates,
      LocalDateTime acceptedAt) {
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
}
