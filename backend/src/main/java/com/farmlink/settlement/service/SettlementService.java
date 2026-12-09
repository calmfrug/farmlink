package com.farmlink.settlement.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.settlement.domain.SettlementRow;
import com.farmlink.settlement.domain.SettlementSource;
import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.dto.SettlementParty;
import com.farmlink.settlement.mapper.SettlementMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettlementService {

  private final SettlementMapper mapper;
  private final Clock clock;

  public SettlementService(SettlementMapper mapper, Clock clock) {
    this.mapper = mapper;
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

  private void insertIgnoringConcurrentDuplicate(SettlementSource source) {
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    try {
      mapper.insert(
          source.applicationId(),
          source.posterId(),
          source.workerId(),
          source.dailyWage(),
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
