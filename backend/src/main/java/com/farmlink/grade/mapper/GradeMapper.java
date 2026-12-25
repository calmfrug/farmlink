package com.farmlink.grade.mapper;

import com.farmlink.grade.domain.GradeChangePeriod;
import com.farmlink.grade.domain.GradeChangeType;
import com.farmlink.grade.domain.GradeHistoryRow;
import com.farmlink.grade.domain.GradeMemberStats;
import com.farmlink.grade.domain.GradePolicy;
import com.farmlink.grade.domain.NewGradeHistory;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface GradeMapper {

  boolean existsPolicy(@Param("gradeCode") String gradeCode);

  List<GradePolicy> findPoliciesHighestFirst();

  boolean existsPolicyUpdatedSince(@Param("since") LocalDate since);

  List<Long> findChangedTargetIds(GradeChangePeriod period);

  List<Long> findTargetIds(
      @Param("targetDate") LocalDate targetDate,
      @Param("afterId") long afterId,
      @Param("limit") int limit);

  List<GradeMemberStats> findStatsByIds(
      @Param("memberIds") Collection<Long> memberIds,
      @Param("targetDate") LocalDate targetDate,
      @Param("since") LocalDate since,
      @Param("settledDays") int settledDays);

  void insertHistory(
      @Param("memberId") Long memberId,
      @Param("beforeGrade") String beforeGrade,
      @Param("afterGrade") String afterGrade,
      @Param("changeType") GradeChangeType changeType,
      @Param("reason") String reason,
      @Param("lockedUntil") LocalDate lockedUntil,
      @Param("changedBy") Long changedBy,
      @Param("createdAt") LocalDateTime createdAt);

  void insertAutoHistories(
      @Param("rows") List<NewGradeHistory> rows, @Param("createdAt") LocalDateTime createdAt);

  List<GradeHistoryRow> findByMemberId(
      @Param("memberId") Long memberId, @Param("limit") int limit, @Param("offset") long offset);

  long countByMemberId(@Param("memberId") Long memberId);
}
