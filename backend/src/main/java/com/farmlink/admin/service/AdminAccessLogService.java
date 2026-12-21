package com.farmlink.admin.service;

import com.farmlink.admin.domain.AccessAction;
import com.farmlink.admin.domain.AdminAccessLogRow;
import com.farmlink.admin.dto.AccessLogItem;
import com.farmlink.admin.dto.AccessLogSearchRequest;
import com.farmlink.admin.mapper.AdminAccessLogMapper;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAccessLogService {

  private final AdminAccessLogMapper mapper;
  private final Clock clock;

  public AdminAccessLogService(AdminAccessLogMapper mapper, Clock clock) {
    this.mapper = mapper;
    this.clock = clock;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void record(Long adminId, AccessAction action, Long targetMemberId, String summary) {
    mapper.insert(
        adminId,
        action,
        targetMemberId,
        summary,
        LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
  }

  @Transactional(readOnly = true)
  public PageResponse<AccessLogItem> list(AccessLogSearchRequest request, PageRequest page) {
    List<AccessLogItem> content =
        mapper.findRows(request, page.size(), page.offset()).stream()
            .map(AdminAccessLogService::toItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countRows(request));
  }

  private static AccessLogItem toItem(AdminAccessLogRow row) {
    return new AccessLogItem(
        row.id(),
        row.adminId(),
        row.adminName(),
        row.action(),
        row.targetMemberId(),
        row.summary(),
        offset(row.createdAt()));
  }

  private static OffsetDateTime offset(LocalDateTime value) {
    return value == null ? null : value.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
