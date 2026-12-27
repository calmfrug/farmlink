package com.farmlink.application.mapper;

import com.farmlink.application.domain.ApplicationDateRow;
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
import com.farmlink.application.domain.LatestApplicationRow;
import com.farmlink.application.domain.NewDispute;
import com.farmlink.application.domain.NewSchedule;
import com.farmlink.application.domain.PendingDateRow;
import com.farmlink.application.domain.PendingJobRow;
import com.farmlink.application.domain.PendingSchedule;
import com.farmlink.application.domain.ScheduleDisputeRow;
import com.farmlink.application.domain.ScheduleOwner;
import com.farmlink.application.domain.WaitingApplication;
import com.farmlink.application.domain.WorkReminderTarget;
import com.farmlink.application.domain.WorkSchedule;
import com.farmlink.application.dto.ApplicationParties;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ApplicationMapper {

  void insert(JobApplication application);

  boolean existsActive(@Param("jobPostId") Long jobPostId, @Param("applicantId") Long applicantId);

  boolean existsRejected(
      @Param("jobPostId") Long jobPostId, @Param("applicantId") Long applicantId);

  int countByApplicantSince(
      @Param("jobPostId") Long jobPostId,
      @Param("applicantId") Long applicantId,
      @Param("since") LocalDateTime since);

  boolean existsAny(@Param("jobPostId") Long jobPostId);

  List<Long> findJobIdsWithAny(@Param("jobPostIds") Collection<Long> jobPostIds);

  List<PendingJobRow> countPendingByJob(@Param("jobPostIds") Collection<Long> jobPostIds);

  List<PendingDateRow> countPendingByDate(@Param("jobPostIds") Collection<Long> jobPostIds);

  boolean existsActiveOfJob(@Param("jobPostId") Long jobPostId);

  Long findPosterIdOfJob(@Param("jobId") Long jobId);

  LatestApplicationRow findLatestOf(
      @Param("jobPostId") Long jobPostId, @Param("applicantId") Long applicantId);

  ApplicationParties findPartiesById(@Param("id") Long id);

  ApplicationParties findPartiesByIdForShare(@Param("id") Long id);

  JobApplication findById(@Param("id") Long id);

  List<JobApplication> findByIds(@Param("ids") Collection<Long> ids);

  JobApplication findByIdForUpdate(@Param("id") Long id);

  List<JobApplication> findByIdsForUpdate(@Param("ids") Collection<Long> ids);

  List<Long> findIdsWithFullDate(@Param("ids") Collection<Long> ids);

  List<JobApplication> findActiveByJob(@Param("jobId") Long jobId);

  List<JobApplication> findActiveByJobForUpdate(@Param("jobId") Long jobId);

  int cancel(
      @Param("id") Long id,
      @Param("before") ApplicationStatus before,
      @Param("canceledBy") CanceledBy canceledBy,
      @Param("canceledAt") LocalDateTime canceledAt,
      @Param("reason") String reason);

  int cancelLocked(
      @Param("ids") Collection<Long> ids,
      @Param("canceledBy") CanceledBy canceledBy,
      @Param("canceledAt") LocalDateTime canceledAt,
      @Param("reason") String reason);

  int cancelAcceptedLocked(
      @Param("ids") Collection<Long> ids,
      @Param("canceledBy") CanceledBy canceledBy,
      @Param("canceledAt") LocalDateTime canceledAt,
      @Param("reason") String reason);

  int reject(
      @Param("id") Long id,
      @Param("decidedAt") LocalDateTime decidedAt,
      @Param("reason") String reason);

  int accept(@Param("id") Long id, @Param("acceptedAt") LocalDateTime acceptedAt);

  void insertSchedules(
      @Param("applicationId") Long applicationId,
      @Param("workerId") Long workerId,
      @Param("schedules") List<NewSchedule> schedules);

  List<Long> lockPendingScheduleIds(@Param("applicationId") Long applicationId);

  int attendPendingBefore(
      @Param("applicationId") Long applicationId,
      @Param("today") LocalDate today,
      @Param("checkedAt") LocalDateTime checkedAt);

  List<Long> findPendingScheduleIdsByApplications(
      @Param("applicationIds") Collection<Long> applicationIds);

  List<Long> lockPendingSchedulesForUpdate(@Param("ids") Collection<Long> ids);

  List<PendingSchedule> findPendingSchedulesForUpdate(@Param("ids") Collection<Long> ids);

  int deletePendingByIds(@Param("ids") Collection<Long> ids);

  int attendLocked(@Param("ids") Collection<Long> ids, @Param("checkedAt") LocalDateTime checkedAt);

  int deletePendingFrom(
      @Param("applicationId") Long applicationId, @Param("today") LocalDate today);

  ApplicationRow findRowById(@Param("id") Long id, @Param("today") LocalDate today);

  List<ApplicationRow> findMineRows(
      @Param("workerId") Long workerId,
      @Param("status") ApplicationStatus status,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countMine(@Param("workerId") Long workerId, @Param("status") ApplicationStatus status);

  List<ApplicationRow> findByJobRows(
      @Param("jobId") Long jobId,
      @Param("status") ApplicationStatus status,
      @Param("workDate") LocalDate workDate,
      @Param("today") LocalDate today,
      @Param("orderBy") String orderBy,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countByJob(
      @Param("jobId") Long jobId,
      @Param("status") ApplicationStatus status,
      @Param("workDate") LocalDate workDate);

  ScheduleOwner findScheduleOwner(@Param("scheduleId") Long scheduleId);

  WorkSchedule findScheduleByIdForUpdate(@Param("scheduleId") Long scheduleId);

  List<WorkSchedule> findSchedulesByApplication(@Param("applicationId") Long applicationId);

  WorkSchedule findScheduleOfWorkerOn(
      @Param("workerId") Long workerId, @Param("workDate") LocalDate workDate);

  List<WorkSchedule> findSchedulesByApplications(
      @Param("applicationIds") Collection<Long> applicationIds);

  int markAttendance(
      @Param("scheduleId") Long scheduleId,
      @Param("before") Attendance before,
      @Param("attendance") Attendance attendance,
      @Param("checkedAt") LocalDateTime checkedAt,
      @Param("checkedBy") CheckedBy checkedBy);

  int markDisputed(@Param("scheduleId") Long scheduleId);

  void insertDispute(NewDispute dispute);

  DisputeOwner findDisputeOwner(@Param("id") Long id);

  DisputeStatus findDisputeStatusForUpdate(@Param("id") Long id);

  int resolveDispute(
      @Param("id") Long id,
      @Param("status") DisputeStatus status,
      @Param("adminId") Long adminId,
      @Param("comment") String comment,
      @Param("processedAt") LocalDateTime processedAt);

  List<DisputeRow> findDisputeRows(
      @Param("status") DisputeStatus status,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countDisputes(@Param("status") DisputeStatus status);

  DisputeRow findDisputeRow(@Param("id") Long id);

  List<ScheduleDisputeRow> findDisputesByApplication(@Param("applicationId") Long applicationId);

  int markCheckin(
      @Param("scheduleId") Long scheduleId,
      @Param("checkinAt") LocalDateTime checkinAt,
      @Param("checkinType") CheckinType checkinType);

  void increaseCheckinFailCount(@Param("scheduleId") Long scheduleId);

  int finish(
      @Param("id") Long id,
      @Param("status") ApplicationStatus status,
      @Param("finishedAt") LocalDateTime finishedAt);

  int finishLocked(
      @Param("ids") Collection<Long> ids,
      @Param("status") ApplicationStatus status,
      @Param("finishedAt") LocalDateTime finishedAt);

  void insertDates(
      @Param("applicationId") Long applicationId, @Param("dates") Collection<LocalDate> dates);

  int deleteDates(
      @Param("applicationId") Long applicationId, @Param("dates") Collection<LocalDate> dates);

  List<LocalDate> findWorkDates(@Param("applicationId") Long applicationId);

  List<ApplicationDateRow> findDatesByApplications(
      @Param("applicationIds") Collection<Long> applicationIds);

  int countAttended(@Param("applicationId") Long applicationId);

  int countAcceptCanceledByPosterSince(
      @Param("jobPostId") Long jobPostId, @Param("since") LocalDateTime since);

  boolean existsAcceptedOfApplicant(@Param("applicantId") Long applicantId);

  boolean existsAcceptedOfPoster(@Param("posterId") Long posterId);

  List<Long> findAppliedIdsOfApplicant(@Param("applicantId") Long applicantId);

  List<Long> findAutoAttendTargetIds(
      @Param("lastWorkDate") LocalDate lastWorkDate,
      @Param("disputableCheckedFrom") LocalDateTime disputableCheckedFrom);

  List<AttendanceNoticeTarget> findAttendanceNoticeTargets(
      @Param("lastWorkDate") LocalDate lastWorkDate);

  List<WorkReminderTarget> findWorkReminderTargets(@Param("workDate") LocalDate workDate);

  List<WaitingApplication> findWaiting(
      @Param("jobId") Long jobId, @Param("dates") Collection<LocalDate> dates);

  List<Long> findIdsWithScheduleConflict(@Param("ids") Collection<Long> ids);

  List<Long> findAppliedIdsOfJobs(@Param("jobIds") List<Long> jobIds);

  List<ExpirableApplication> findExpirableApplications(
      @Param("appliedBefore") LocalDateTime appliedBefore);

  List<Long> findAppliedIdsOfApplicantInJobs(
      @Param("applicantId") Long applicantId, @Param("jobIds") List<Long> jobIds);
}
