package com.farmlink.notification.mapper;

import com.farmlink.notification.domain.PushTarget;
import java.time.LocalDateTime;
import java.util.List;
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

  List<PushTarget> findByMember(@Param("memberId") Long memberId);

  Boolean findPushEnabled(@Param("memberId") Long memberId);

  void upsertSetting(
      @Param("memberId") Long memberId,
      @Param("pushEnabled") boolean pushEnabled,
      @Param("updatedAt") LocalDateTime updatedAt);

  int deleteOfMember(@Param("memberId") Long memberId);

  int deleteSettingOfMember(@Param("memberId") Long memberId);
}
