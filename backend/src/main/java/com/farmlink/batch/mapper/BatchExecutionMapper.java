package com.farmlink.batch.mapper;

import com.farmlink.batch.domain.BatchExecutionRow;
import com.farmlink.batch.domain.BatchStepRow;
import com.farmlink.batch.domain.LastDailyExecution;
import com.farmlink.batch.domain.LastGradeExecution;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface BatchExecutionMapper {

  LastDailyExecution findLast(
      @Param("jobName") String jobName, @Param("targetDate") String targetDate);

  LocalDate findFirstTargetDate(@Param("jobName") String jobName);

  LastGradeExecution findLatestGradeBefore(@Param("stepExecutionId") long stepExecutionId);

  List<BatchExecutionRow> findExecutions(
      @Param("jobName") String jobName, @Param("limit") int limit, @Param("offset") long offset);

  long countExecutions(@Param("jobName") String jobName);

  List<BatchStepRow> findSteps(@Param("jobExecutionIds") List<Long> jobExecutionIds);
}
