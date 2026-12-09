package com.farmlink.application.mapper;

import com.farmlink.application.domain.JobApplication;
import com.farmlink.job.dto.MyApplicationRef;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ApplicationMapper {

  void insert(JobApplication application);

  boolean existsActive(@Param("jobPostId") Long jobPostId, @Param("applicantId") Long applicantId);

  boolean existsRejected(
      @Param("jobPostId") Long jobPostId, @Param("applicantId") Long applicantId);

  boolean existsAny(@Param("jobPostId") Long jobPostId);

  boolean existsActiveOfJob(@Param("jobPostId") Long jobPostId);

  MyApplicationRef findLatestOf(
      @Param("jobPostId") Long jobPostId, @Param("applicantId") Long applicantId);
}
