package com.farmlink.job.mapper;

import com.farmlink.job.domain.CloseRecruitingTarget;
import com.farmlink.job.domain.JobCursor;
import com.farmlink.job.domain.JobDateSlotRow;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobFileRow;
import com.farmlink.job.domain.JobFileViewRow;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobPostFile;
import com.farmlink.job.domain.JobScanEndRow;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobSummaryRow;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.domain.OpenDateRow;
import com.farmlink.job.dto.DateSlot;
import com.farmlink.job.dto.JobDateCount;
import com.farmlink.job.dto.JobFileItem;
import com.farmlink.job.dto.JobSearchLocation;
import com.farmlink.job.dto.JobView;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface JobMapper {

  void insert(JobPost post);

  Long findIdByRequestKey(@Param("posterId") Long posterId, @Param("requestKey") String requestKey);

  int countByPosterSince(@Param("posterId") Long posterId, @Param("since") LocalDateTime since);

  long sumFileBytesByPoster(@Param("posterId") Long posterId);

  void insertWorkDates(
      @Param("jobPostId") Long jobPostId, @Param("workDates") List<LocalDate> workDates);

  JobDetailRow findDetailRow(@Param("id") Long id, @Param("today") LocalDate today);

  List<LocalDate> findWorkDates(@Param("jobPostId") Long jobPostId);

  JobViewRow findViewRow(@Param("id") Long id);

  String findTitle(@Param("id") Long id);

  List<JobFileItem> findFiles(@Param("jobPostId") Long jobPostId);

  List<JobSummaryRow> findMine(
      @Param("posterId") Long posterId,
      @Param("status") JobStatus status,
      @Param("today") LocalDate today,
      @Param("limit") int limit,
      @Param("offset") long offset);

  List<OpenDateRow> findEarliestOpenDates(
      @Param("posterId") Long posterId, @Param("today") LocalDate today);

  long countMine(@Param("posterId") Long posterId, @Param("status") JobStatus status);

  List<JobSummaryRow> search(
      @Param("keyword") String keyword,
      @Param("searchType") String searchType,
      @Param("regionCodes") List<String> regionCodes,
      @Param("cropCodes") List<String> cropCodes,
      @Param("workTypeCodes") List<String> workTypeCodes,
      @Param("dateFrom") LocalDate dateFrom,
      @Param("dateTo") LocalDate dateTo,
      @Param("minWage") Integer minWage,
      @Param("wageType") String wageType,
      @Param("viewerId") Long viewerId,
      @Param("hiddenNumber") String hiddenNumber,
      @Param("location") JobSearchLocation location,
      @Param("orderBy") String orderBy,
      @Param("after") JobCursor after,
      @Param("scanEnd") JobCursor scanEnd,
      @Param("today") LocalDate today,
      @Param("limit") int limit,
      @Param("offset") long offset);

  List<JobScanEndRow> findScanEndAndNext(
      @Param("orderBy") String orderBy,
      @Param("after") JobCursor after,
      @Param("offset") int offset);

  long countSearch(
      @Param("keyword") String keyword,
      @Param("searchType") String searchType,
      @Param("regionCodes") List<String> regionCodes,
      @Param("cropCodes") List<String> cropCodes,
      @Param("workTypeCodes") List<String> workTypeCodes,
      @Param("dateFrom") LocalDate dateFrom,
      @Param("dateTo") LocalDate dateTo,
      @Param("minWage") Integer minWage,
      @Param("wageType") String wageType,
      @Param("viewerId") Long viewerId,
      @Param("hiddenNumber") String hiddenNumber,
      @Param("location") JobSearchLocation location,
      @Param("scanEnd") JobCursor scanEnd,
      @Param("today") LocalDate today,
      @Param("limit") int limit);

  List<JobDateCount> countByDate(
      @Param("keyword") String keyword,
      @Param("searchType") String searchType,
      @Param("regionCodes") List<String> regionCodes,
      @Param("cropCodes") List<String> cropCodes,
      @Param("workTypeCodes") List<String> workTypeCodes,
      @Param("dateFrom") LocalDate dateFrom,
      @Param("dateTo") LocalDate dateTo,
      @Param("minWage") Integer minWage,
      @Param("wageType") String wageType,
      @Param("viewerId") Long viewerId,
      @Param("hiddenNumber") String hiddenNumber,
      @Param("location") JobSearchLocation location,
      @Param("today") LocalDate today,
      @Param("scanMax") int scanMax);

  List<JobSummaryRow> findForAdmin(
      @Param("status") JobStatus status,
      @Param("keyword") String keyword,
      @Param("blinded") boolean blinded,
      @Param("today") LocalDate today,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countForAdmin(
      @Param("status") JobStatus status,
      @Param("keyword") String keyword,
      @Param("blinded") boolean blinded);

  JobView findForUpdate(@Param("id") Long id);

  int hidePost(
      @Param("id") Long id,
      @Param("reason") String reason,
      @Param("adminId") Long adminId,
      @Param("now") LocalDateTime now);

  int cancelPost(
      @Param("id") Long id, @Param("reason") String reason, @Param("now") LocalDateTime now);

  JobPost findPostForUpdate(@Param("id") Long id);

  List<JobPost> findPostsForUpdate(@Param("ids") Collection<Long> ids);

  List<JobPost> findAvailablePostsForUpdate(@Param("ids") Collection<Long> ids);

  JobPost findPostForShare(@Param("id") Long id);

  int updateStatus(
      @Param("id") Long id, @Param("status") JobStatus status, @Param("now") LocalDateTime now);

  int addAccepted(
      @Param("jobPostId") Long jobPostId,
      @Param("dates") Collection<LocalDate> dates,
      @Param("delta") int delta);

  List<LocalDate> findFullDates(
      @Param("jobPostId") Long jobPostId,
      @Param("headcount") int headcount,
      @Param("dates") Collection<LocalDate> dates);

  boolean existsVacantDate(@Param("jobPostId") Long jobPostId, @Param("headcount") int headcount);

  List<DateSlot> findDateSlots(@Param("jobPostId") Long jobPostId);

  List<JobDateSlotRow> findDateSlotsByJobs(@Param("jobPostIds") Collection<Long> jobPostIds);

  boolean existsBlindedAccess(@Param("jobPostId") Long jobPostId, @Param("viewerId") Long viewerId);

  int blindPost(@Param("id") Long id, @Param("now") LocalDateTime now);

  int unblindPost(@Param("id") Long id, @Param("now") LocalDateTime now);

  List<Long> findExpiredBlindIds(@Param("before") LocalDateTime before);

  boolean existsWorkedApplication(@Param("jobPostId") Long jobPostId);

  int findMaxAcceptedCount(@Param("jobPostId") Long jobPostId);

  int updatePost(JobPost post);

  int deleteWorkDates(@Param("jobPostId") Long jobPostId);

  int countFiles(@Param("jobPostId") Long jobPostId);

  void insertFile(JobPostFile file);

  JobFileRow findFileOfJob(@Param("jobPostId") Long jobPostId, @Param("fileId") Long fileId);

  JobFileViewRow findFileViewRow(@Param("fileId") Long fileId);

  int deleteFile(@Param("fileId") Long fileId);

  List<String> findStoredNames(@Param("jobPostId") Long jobPostId);

  List<String> findExistingStoredNames(@Param("names") Collection<String> names);

  int deletePost(@Param("id") Long id);

  List<Long> findIdsByPoster(@Param("posterId") Long posterId);

  boolean existsInProgressByPoster(@Param("posterId") Long posterId);

  List<CloseRecruitingTarget> findCloseRecruitingTargets(@Param("targetDate") LocalDate targetDate);

  List<Long> findExpiredOpenIdsIn(
      @Param("targetDate") LocalDate targetDate, @Param("jobIds") Collection<Long> jobIds);

  List<Long> findStartedRecruitingIdsIn(
      @Param("targetDate") LocalDate targetDate, @Param("jobIds") Collection<Long> jobIds);

  int closeLocked(@Param("ids") Collection<Long> ids, @Param("now") LocalDateTime now);

  List<Long> findFinishedClosedIds(@Param("targetDate") LocalDate targetDate);

  List<Long> findIdsWithAcceptedIn(@Param("ids") Collection<Long> ids);

  int completeLocked(@Param("ids") Collection<Long> ids, @Param("now") LocalDateTime now);

  int clearPost(@Param("id") Long id, @Param("now") LocalDateTime now);

  int deleteFilesOfPost(@Param("jobPostId") Long jobPostId);
}
