package com.farmlink.notification.mapper;

import com.farmlink.notification.domain.NotificationOutboxRow;
import com.farmlink.notification.domain.NotificationOutboxSendRow;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NotificationOutboxMapper {

  void insertAll(@Param("rows") List<NotificationOutboxRow> rows);

  List<Long> findDuePendingIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

  NotificationOutboxSendRow findSendRow(@Param("id") Long id);

  int markSent(@Param("id") Long id, @Param("sentAt") LocalDateTime sentAt);

  int markSkipped(@Param("id") Long id, @Param("sentAt") LocalDateTime sentAt);

  int markRetry(
      @Param("id") Long id,
      @Param("attemptCount") int attemptCount,
      @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
      @Param("lastError") String lastError);

  int markFailed(
      @Param("id") Long id,
      @Param("attemptCount") int attemptCount,
      @Param("lastError") String lastError);
}
