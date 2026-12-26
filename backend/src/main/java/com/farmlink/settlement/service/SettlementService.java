package com.farmlink.settlement.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.sql.LockedRows;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.domain.SettlementInsert;
import com.farmlink.settlement.domain.SettlementRole;
import com.farmlink.settlement.domain.SettlementRow;
import com.farmlink.settlement.domain.SettlementSource;
import com.farmlink.settlement.domain.SettlementStatus;
import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.dto.SettlementParty;
import com.farmlink.settlement.mapper.SettlementMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettlementService {

  private final SettlementMapper mapper;
  private final NotificationService notificationService;
  private final Clock clock;

  public SettlementService(
      SettlementMapper mapper, NotificationService notificationService, Clock clock) {
    this.mapper = mapper;
    this.notificationService = notificationService;
    this.clock = clock;
  }

  @Transactional
  public Optional<SettlementItem> createFor(Long applicationId) {
    SettlementSource source = mapper.findSourceForShare(applicationId);
    if (source == null || source.workDays() == 0) {
      return Optional.empty();
    }
    SettlementRow existing = mapper.findByApplicationId(applicationId);
    if (existing == null) {
      insertIgnoringConcurrentDuplicate(source);
      existing = mapper.findByApplicationId(applicationId);
    }
    return Optional.of(toItem(existing));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void createForAll(Collection<Long> applicationIds) {
    if (applicationIds.isEmpty()) {
      return;
    }
    List<SettlementInsert> rows =
        mapper.findSourcesForAll(new TreeSet<>(applicationIds)).stream()
            .filter(source -> source.workDays() > 0)
            .map(SettlementInsert::of)
            .toList();
    if (rows.isEmpty()) {
      return;
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    mapper.insertAll(rows, now);
  }

  @Transactional(readOnly = true)
  public PageResponse<SettlementItem> list(
      Long memberId, SettlementRole role, SettlementStatus status, PageRequest page) {
    List<SettlementItem> content =
        mapper.findRows(memberId, role, status, page.size(), page.offset()).stream()
            .map(SettlementService::toItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.count(memberId, role, status));
  }

  @Transactional(readOnly = true)
  public List<SettlementItem> listCreatedBetween(LocalDate from, LocalDate to, int limit) {
    return mapper.findRowsCreatedBetween(from.atStartOfDay(), endOfDay(to), limit).stream()
        .map(SettlementService::toItem)
        .toList();
  }

  private static LocalDateTime endOfDay(LocalDate date) {
    return date.atTime(LocalTime.of(23, 59, 59));
  }

  @Transactional
  public SettlementItem markPaid(Long settlementId, Long posterId) {
    SettlementRow row = mapper.findByIdForUpdate(settlementId);
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!row.posterId().equals(posterId)) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    if (row.status() != SettlementStatus.UNPAID) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LockedRows.requireOne(
        mapper.markPaid(settlementId, LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS)));
    notificationService.notify(
        row.workerId(),
        NotificationType.SETTLEMENT_PAID,
        row.jobPostId(),
        row.applicationId(),
        row.jobTitle());
    return toItem(mapper.findById(settlementId));
  }

  private void insertIgnoringConcurrentDuplicate(SettlementSource source) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    try {
      mapper.insert(
          source.applicationId(),
          source.posterId(),
          source.workerId(),
          source.dailyWage(),
          source.hourlyWage(),
          source.workMinutes(),
          source.workDays(),
          source.amount(),
          now);
    } catch (DuplicateKeyException ignored) {
      return;
    }
  }

  private static SettlementItem toItem(SettlementRow row) {
    return new SettlementItem(
        row.id(),
        row.applicationId(),
        row.jobTitle(),
        new SettlementParty(row.posterId(), row.posterName()),
        new SettlementParty(row.workerId(), row.workerName()),
        row.dailyWage(),
        row.hourlyWage(),
        row.workMinutes(),
        row.workDays(),
        row.amount(),
        row.status(),
        offset(row.paidAt()),
        offset(row.createdAt()));
  }

  private static OffsetDateTime offset(LocalDateTime value) {
    return value == null ? null : value.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
