package com.farmlink.notification.mapper;

import com.farmlink.notification.domain.NewNotification;
import com.farmlink.notification.domain.NotificationRow;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NotificationMapper {

  void insert(List<NewNotification> notifications);

  List<String> findExistingDedupeKeys(@Param("keys") Collection<String> keys);

  List<NotificationRow> findByMember(
      @Param("memberId") Long memberId,
      @Param("visibleFrom") LocalDateTime visibleFrom,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countByMember(
      @Param("memberId") Long memberId, @Param("visibleFrom") LocalDateTime visibleFrom);

  long countUnread(
      @Param("memberId") Long memberId, @Param("visibleFrom") LocalDateTime visibleFrom);

  NotificationRow findById(@Param("id") Long id);

  int markRead(@Param("id") Long id, @Param("readAt") LocalDateTime readAt);

  List<Long> findUnreadIds(
      @Param("memberId") Long memberId, @Param("visibleFrom") LocalDateTime visibleFrom);

  int markReadByIds(@Param("ids") List<Long> ids, @Param("readAt") LocalDateTime readAt);

  List<Long> findIdsCreatedBefore(@Param("before") LocalDateTime before, @Param("limit") int limit);

  int deleteByIds(@Param("ids") List<Long> ids);

  int deleteOfMember(@Param("memberId") Long memberId);
}
