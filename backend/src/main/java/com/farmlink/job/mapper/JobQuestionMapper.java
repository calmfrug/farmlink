package com.farmlink.job.mapper;

import com.farmlink.job.domain.JobQuestion;
import com.farmlink.job.domain.JobQuestionRow;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface JobQuestionMapper {

  List<JobQuestionRow> findByJob(
      @Param("jobPostId") Long jobPostId, @Param("limit") int limit, @Param("offset") long offset);

  long countByJob(@Param("jobPostId") Long jobPostId);

  int countByAsker(@Param("jobPostId") Long jobPostId, @Param("askerId") Long askerId);

  JobQuestionRow findRowById(@Param("id") Long id);

  void insert(JobQuestion question);

  int deleteUnanswered(@Param("id") Long id);

  int delete(@Param("id") Long id);
}
