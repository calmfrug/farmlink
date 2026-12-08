package com.farmlink.job.mapper;

import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobPost;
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
}
