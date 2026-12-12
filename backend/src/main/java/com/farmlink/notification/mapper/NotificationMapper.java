package com.farmlink.notification.mapper;

import com.farmlink.notification.domain.NotificationRow;
import com.farmlink.notification.domain.NotificationType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NotificationMapper {

  void insert(
      @Param("memberIds") Collection<Long> memberIds,
      @Param("type") NotificationType type,
      @Param("message") String message,
      @Param("jobPostId") Long jobPostId,
      @Param("applicationId") Long applicationId,
      @Param("createdAt") LocalDateTime createdAt);

  List<NotificationRow> findByMember(
      @Param("memberId") Long memberId, @Param("limit") int limit, @Param("offset") long offset);

  long countByMember(@Param("memberId") Long memberId);

  long countUnread(@Param("memberId") Long memberId);

  NotificationRow findById(@Param("id") Long id);

  int markRead(@Param("id") Long id, @Param("readAt") LocalDateTime readAt);

  int markAllRead(@Param("memberId") Long memberId, @Param("readAt") LocalDateTime readAt);
}
