package com.farmlink.job.mapper;

import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobSummaryRow;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.JobFileItem;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface JobMapper {

  void insert(JobPost post);

  void insertWorkDates(
      @Param("jobPostId") Long jobPostId, @Param("workDates") List<LocalDate> workDates);

  JobDetailRow findDetailRow(@Param("id") Long id);

  List<LocalDate> findWorkDates(@Param("jobPostId") Long jobPostId);

  JobViewRow findViewRow(@Param("id") Long id);

  List<JobFileItem> findFiles(@Param("jobPostId") Long jobPostId);

  List<JobSummaryRow> findMine(
      @Param("posterId") Long posterId,
      @Param("status") JobStatus status,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countMine(@Param("posterId") Long posterId, @Param("status") JobStatus status);

  List<JobSummaryRow> search(
      @Param("regionCode") String regionCode,
      @Param("cropCode") String cropCode,
      @Param("workTypeCode") String workTypeCode,
      @Param("dateFrom") LocalDate dateFrom,
      @Param("dateTo") LocalDate dateTo,
      @Param("minWage") Integer minWage,
      @Param("orderBy") String orderBy,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countSearch(
      @Param("regionCode") String regionCode,
      @Param("cropCode") String cropCode,
      @Param("workTypeCode") String workTypeCode,
      @Param("dateFrom") LocalDate dateFrom,
      @Param("dateTo") LocalDate dateTo,
      @Param("minWage") Integer minWage);
}
