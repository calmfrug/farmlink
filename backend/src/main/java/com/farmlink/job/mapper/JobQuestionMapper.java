package com.farmlink.job.mapper;

import com.farmlink.job.domain.JobQuestion;
import com.farmlink.job.domain.JobQuestionRow;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface JobQuestionMapper {

  List<JobQuestionRow> findByJob(
      @Param("jobPostId") Long jobPostId, @Param("limit") int limit, @Param("offset") long offset);

  long countByJob(@Param("jobPostId") Long jobPostId);

  int countByAsker(@Param("jobPostId") Long jobPostId, @Param("askerId") Long askerId);

  int countByAskerSince(@Param("askerId") Long askerId, @Param("since") LocalDateTime since);

  JobQuestionRow findRowById(@Param("id") Long id);

  void insert(JobQuestion question);

  int answerIfUnanswered(
      @Param("id") Long id,
      @Param("answer") String answer,
      @Param("answeredAt") LocalDateTime answeredAt);

  int overwriteAnswer(
      @Param("id") Long id,
      @Param("answer") String answer,
      @Param("answeredAt") LocalDateTime answeredAt);

  int deleteUnanswered(@Param("id") Long id);

  int delete(@Param("id") Long id);

  List<Long> findIdsByJob(@Param("jobPostId") Long jobPostId);

  List<Long> findIdsByAsker(@Param("askerId") Long askerId);

  int clearAnswer(@Param("id") Long id);

  int clearContent(@Param("id") Long id);
}
