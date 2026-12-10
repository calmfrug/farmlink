package com.farmlink.report.mapper;

import com.farmlink.member.domain.MemberType;
import com.farmlink.report.domain.Report;
import com.farmlink.report.domain.ReportRow;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ReportMapper {

  MemberType findMemberType(@Param("memberId") Long memberId);

  boolean existsJobPost(@Param("jobPostId") Long jobPostId);

  boolean existsApplicationOf(
      @Param("jobPostId") Long jobPostId, @Param("applicantId") Long applicantId);

  void insert(Report report);

  ReportRow findRowById(@Param("id") Long id);

  List<ReportRow> findRowsByReporter(
      @Param("reporterId") Long reporterId,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countByReporter(@Param("reporterId") Long reporterId);
}
