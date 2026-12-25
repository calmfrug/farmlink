package com.farmlink.notification.mapper;

import com.farmlink.notification.domain.DueOutboxRow;
import com.farmlink.notification.domain.NotificationOutboxAdminRow;
import com.farmlink.notification.domain.NotificationOutboxRow;
import com.farmlink.notification.domain.NotificationOutboxSendRow;
import com.farmlink.notification.domain.OutboxStatus;
import com.farmlink.notification.dto.OutboxSummary;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NotificationOutboxMapper {

  void insertAll(@Param("rows") List<NotificationOutboxRow> rows);

  List<DueOutboxRow> findDuePending(
      @Param("now") LocalDateTime now,
      @Param("after") DueOutboxRow after,
      @Param("limit") int limit,
      @Param("retries") boolean retries);

  NotificationOutboxSendRow findSendRow(@Param("id") Long id, @Param("dueAt") LocalDateTime dueAt);

  int markSent(@Param("id") Long id, @Param("sentAt") LocalDateTime sentAt);

  int markSkipped(
      @Param("id") Long id,
      @Param("attemptCount") int attemptCount,
      @Param("sentAt") LocalDateTime sentAt);

  int recordAttempt(
      @Param("id") Long id,
      @Param("attemptCount") int attemptCount,
      @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

  int defer(
      @Param("id") Long id,
      @Param("attemptCount") int attemptCount,
      @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

  int markRetry(
      @Param("id") Long id,
      @Param("attemptCount") int attemptCount,
      @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
      @Param("lastError") String lastError);

  int markFailed(
      @Param("id") Long id,
      @Param("attemptCount") int attemptCount,
      @Param("lastError") String lastError);

  OutboxSummary summary(@Param("since") LocalDateTime since);

  List<NotificationOutboxAdminRow> findAdminRows(
      @Param("status") OutboxStatus status,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countAdminRows(@Param("status") OutboxStatus status);

  NotificationOutboxAdminRow findAdminRowById(@Param("id") Long id);

  int retryFailed(@Param("id") Long id, @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

  List<Long> findExpiredIds(
      @Param("finishedBefore") LocalDateTime finishedBefore,
      @Param("pendingBefore") LocalDateTime pendingBefore,
      @Param("limit") int limit);

  int deleteExpiredByIds(
      @Param("ids") List<Long> ids, @Param("pendingBefore") LocalDateTime pendingBefore);
}
