package com.farmlink.grade.mapper;

import com.farmlink.grade.domain.GradeChangeType;
import com.farmlink.grade.domain.GradeHistoryRow;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface GradeMapper {

  boolean existsPolicy(@Param("gradeCode") String gradeCode);

  void insertHistory(
      @Param("memberId") Long memberId,
      @Param("beforeGrade") String beforeGrade,
      @Param("afterGrade") String afterGrade,
      @Param("changeType") GradeChangeType changeType,
      @Param("reason") String reason,
      @Param("lockedUntil") LocalDate lockedUntil,
      @Param("changedBy") Long changedBy,
      @Param("createdAt") LocalDateTime createdAt);

  List<GradeHistoryRow> findByMemberId(
      @Param("memberId") Long memberId, @Param("limit") int limit, @Param("offset") long offset);

  long countByMemberId(@Param("memberId") Long memberId);
}
