package com.farmlink.seeker.mapper;

import com.farmlink.seeker.domain.JobOffer;
import com.farmlink.seeker.domain.JobOfferRow;
import com.farmlink.seeker.domain.OfferStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface JobOfferMapper {

  void insert(JobOffer offer);

  void insertDates(@Param("offerId") Long offerId, @Param("dates") Collection<LocalDate> dates);

  List<LocalDate> findWorkDates(@Param("offerId") Long offerId);

  JobOffer findById(@Param("id") Long id);

  JobOffer findByIdForUpdate(@Param("id") Long id);

  List<JobOffer> findByIdsForUpdate(@Param("ids") Collection<Long> ids);

  int cancelByPoster(@Param("id") Long id, @Param("now") LocalDateTime now);

  int acceptByWorker(
      @Param("id") Long id,
      @Param("applicationId") Long applicationId,
      @Param("now") LocalDateTime now);

  int declineByWorker(@Param("id") Long id, @Param("now") LocalDateTime now);

  int cancelBySystemLocked(@Param("ids") Collection<Long> ids, @Param("now") LocalDateTime now);

  List<Long> findOfferedIdsOfWorker(@Param("workerId") Long workerId);

  List<Long> findOfferedIdsOfPoster(@Param("posterId") Long posterId);

  List<Long> findOfferedIdsBetween(
      @Param("posterId") Long posterId, @Param("workerId") Long workerId);

  List<Long> findOfferedIdsOfJobs(@Param("jobPostIds") Collection<Long> jobPostIds);

  boolean existsOffered(@Param("jobPostId") Long jobPostId, @Param("workerId") Long workerId);

  boolean existsDeclined(@Param("jobPostId") Long jobPostId, @Param("workerId") Long workerId);

  int countToWorkerSince(
      @Param("jobPostId") Long jobPostId,
      @Param("workerId") Long workerId,
      @Param("since") LocalDateTime since);

  int countOffered(@Param("jobPostId") Long jobPostId);

  boolean existsOfferedOfJob(@Param("jobPostId") Long jobPostId);

  List<Long> findJobIdsWithOffered(@Param("jobPostIds") Collection<Long> jobPostIds);

  JobOfferRow findRowById(@Param("id") Long id, @Param("today") LocalDate today);

  List<JobOfferRow> findByJobRows(
      @Param("jobPostId") Long jobPostId,
      @Param("status") OfferStatus status,
      @Param("today") LocalDate today,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countByJob(@Param("jobPostId") Long jobPostId, @Param("status") OfferStatus status);

  List<JobOfferRow> findReceivedRows(
      @Param("workerId") Long workerId,
      @Param("status") OfferStatus status,
      @Param("today") LocalDate today,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countReceived(@Param("workerId") Long workerId, @Param("status") OfferStatus status);

  List<Long> findIdsByPoster(@Param("posterId") Long posterId);

  int clearMessage(@Param("id") Long id);
}
