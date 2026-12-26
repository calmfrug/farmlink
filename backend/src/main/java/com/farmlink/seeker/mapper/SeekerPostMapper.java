package com.farmlink.seeker.mapper;

import com.farmlink.job.domain.WageType;
import com.farmlink.seeker.domain.SeekerPost;
import com.farmlink.seeker.domain.SeekerPostCursor;
import com.farmlink.seeker.domain.SeekerPostDateRow;
import com.farmlink.seeker.domain.SeekerPostRow;
import com.farmlink.seeker.domain.SeekerPostStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SeekerPostMapper {

  void insert(SeekerPost post);

  int countByMemberSince(@Param("memberId") Long memberId, @Param("since") LocalDateTime since);

  void insertDates(@Param("seekerPostId") Long seekerPostId, @Param("dates") List<LocalDate> dates);

  int deleteDates(@Param("seekerPostId") Long seekerPostId);

  SeekerPost findById(@Param("id") Long id);

  SeekerPost findByIdForShare(@Param("id") Long id);

  SeekerPost findByIdForUpdate(@Param("id") Long id);

  SeekerPost findOpenByMemberForUpdate(@Param("memberId") Long memberId);

  boolean isVisibleTo(@Param("id") Long id, @Param("viewerId") Long viewerId);

  int update(SeekerPost post);

  int close(@Param("id") Long id, @Param("now") LocalDateTime now);

  SeekerPostRow findDetailRow(@Param("id") Long id, @Param("today") LocalDate today);

  List<LocalDate> findDates(@Param("seekerPostId") Long seekerPostId);

  List<SeekerPostCursor> findScanEndAndNext(
      @Param("after") SeekerPostCursor after, @Param("offset") int offset);

  List<SeekerPostRow> search(
      @Param("viewerId") Long viewerId,
      @Param("keyword") String keyword,
      @Param("searchType") String searchType,
      @Param("regionCodes") List<String> regionCodes,
      @Param("workTypeCodes") List<String> workTypeCodes,
      @Param("dateFrom") LocalDate dateFrom,
      @Param("dateTo") LocalDate dateTo,
      @Param("maxWage") Integer maxWage,
      @Param("wageType") WageType wageType,
      @Param("availableOn") List<LocalDate> availableOn,
      @Param("after") SeekerPostCursor after,
      @Param("scanEnd") SeekerPostCursor scanEnd,
      @Param("today") LocalDate today,
      @Param("limit") int limit);

  List<SeekerPostDateRow> findMatchedDates(
      @Param("ids") List<Long> ids,
      @Param("availableOn") List<LocalDate> availableOn,
      @Param("today") LocalDate today);

  List<SeekerPostRow> findForAdmin(
      @Param("status") SeekerPostStatus status,
      @Param("keyword") String keyword,
      @Param("blinded") boolean blinded,
      @Param("today") LocalDate today,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countForAdmin(
      @Param("status") SeekerPostStatus status,
      @Param("keyword") String keyword,
      @Param("blinded") boolean blinded);

  int blindPost(@Param("id") Long id, @Param("now") LocalDateTime now);

  int unblindPost(@Param("id") Long id, @Param("now") LocalDateTime now);

  List<Long> findExpiredBlindIds(@Param("before") LocalDateTime before);

  int hide(
      @Param("id") Long id,
      @Param("reason") String reason,
      @Param("adminId") Long adminId,
      @Param("now") LocalDateTime now);

  List<SeekerPostRow> findMine(
      @Param("memberId") Long memberId,
      @Param("status") SeekerPostStatus status,
      @Param("today") LocalDate today,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countMine(@Param("memberId") Long memberId, @Param("status") SeekerPostStatus status);

  List<Long> findIdsByMember(@Param("memberId") Long memberId);

  int clearIntro(@Param("id") Long id, @Param("now") LocalDateTime now);
}
