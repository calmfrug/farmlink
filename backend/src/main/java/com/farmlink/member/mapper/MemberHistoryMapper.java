package com.farmlink.member.mapper;

import com.farmlink.member.domain.MemberHistoryAction;
import com.farmlink.member.domain.MemberHistoryRow;
import com.farmlink.member.domain.StoredHistoryChanges;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MemberHistoryMapper {

  void insert(
      @Param("memberId") Long memberId,
      @Param("adminId") Long adminId,
      @Param("action") MemberHistoryAction action,
      @Param("changes") String changes,
      @Param("reason") String reason,
      @Param("createdAt") LocalDateTime createdAt);

  List<MemberHistoryRow> findByMemberId(
      @Param("memberId") Long memberId, @Param("limit") int limit, @Param("offset") long offset);

  long countByMemberId(@Param("memberId") Long memberId);

  void anonymizeByMemberId(@Param("memberId") Long memberId);

  List<StoredHistoryChanges> findPhoneReencryptTargets(
      @Param("lastId") long lastId,
      @Param("activePrefix") String activePrefix,
      @Param("limit") int limit);

  int reencryptPhoneChanges(
      @Param("id") Long id,
      @Param("newChanges") String newChanges,
      @Param("storedChanges") String storedChanges);
}
