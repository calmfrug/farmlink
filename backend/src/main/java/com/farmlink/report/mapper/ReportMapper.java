package com.farmlink.report.mapper;

import com.farmlink.member.domain.MemberType;
import com.farmlink.report.domain.PastReportRow;
import com.farmlink.report.domain.Report;
import com.farmlink.report.domain.ReportAdminRow;
import com.farmlink.report.domain.ReportDealingRow;
import com.farmlink.report.domain.ReportLock;
import com.farmlink.report.domain.ReportRow;
import com.farmlink.report.domain.ReportStatus;
import com.farmlink.report.dto.ReportSearchRequest;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ReportMapper {

  MemberType findMemberType(@Param("memberId") Long memberId);

  int countBlindingPostReports(
      @Param("jobPostId") Long jobPostId,
      @Param("targetId") Long targetId,
      @Param("clearedAt") LocalDateTime clearedAt,
      @Param("joinedBefore") LocalDateTime joinedBefore);

  int countBlindingSeekerPostReports(
      @Param("seekerPostId") Long seekerPostId,
      @Param("clearedAt") LocalDateTime clearedAt,
      @Param("joinedBefore") LocalDateTime joinedBefore);

  Long findJobPosterId(@Param("jobPostId") Long jobPostId);

  Long findSeekerPostAuthorId(@Param("seekerPostId") Long seekerPostId);

  boolean existsByJobPost(@Param("jobPostId") Long jobPostId);

  List<Long> findJobIdsWithReport(@Param("jobPostIds") Collection<Long> jobPostIds);

  boolean existsApplicationOf(
      @Param("jobPostId") Long jobPostId, @Param("applicantId") Long applicantId);

  void insert(Report report);

  ReportRow findRowById(@Param("id") Long id);

  List<ReportRow> findRowsByReporter(
      @Param("reporterId") Long reporterId,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countByReporter(@Param("reporterId") Long reporterId);

  List<ReportRow> search(
      @Param("condition") ReportSearchRequest condition,
      @Param("fromAt") LocalDateTime fromAt,
      @Param("toAt") LocalDateTime toAt,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countSearch(
      @Param("condition") ReportSearchRequest condition,
      @Param("fromAt") LocalDateTime fromAt,
      @Param("toAt") LocalDateTime toAt);

  ReportLock findByIdForUpdate(@Param("id") Long id);

  void process(
      @Param("id") Long id,
      @Param("status") ReportStatus status,
      @Param("adminId") Long adminId,
      @Param("adminComment") String adminComment,
      @Param("blockId") Long blockId,
      @Param("processedAt") LocalDateTime processedAt);

  ReportAdminRow findAdminRowById(@Param("id") Long id);

  List<ReportDealingRow> findDealings(
      @Param("reporterId") Long reporterId, @Param("targetId") Long targetId);

  List<PastReportRow> findPastReports(
      @Param("reportId") Long reportId,
      @Param("reporterId") Long reporterId,
      @Param("targetId") Long targetId);
}
