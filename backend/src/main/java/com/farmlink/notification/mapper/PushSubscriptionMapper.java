package com.farmlink.notification.mapper;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PushSubscriptionMapper {

  void upsertSubscription(
      @Param("memberId") Long memberId,
      @Param("endpoint") String endpoint,
      @Param("p256dh") String p256dh,
      @Param("auth") String auth,
      @Param("now") LocalDateTime now);

  long countByMember(@Param("memberId") Long memberId);

  int deleteOldest(
      @Param("memberId") Long memberId,
      @Param("endpoint") String endpoint,
      @Param("limit") int limit);

  int deleteByMemberAndEndpoint(
      @Param("memberId") Long memberId, @Param("endpoint") String endpoint);

  Boolean findPushEnabled(@Param("memberId") Long memberId);

  void upsertSetting(
      @Param("memberId") Long memberId,
      @Param("pushEnabled") boolean pushEnabled,
      @Param("updatedAt") LocalDateTime updatedAt);
}
