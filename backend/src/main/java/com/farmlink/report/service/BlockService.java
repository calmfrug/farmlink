package com.farmlink.report.service;

import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.service.MemberService;
import com.farmlink.report.domain.BlockPair;
import com.farmlink.report.domain.BlockRow;
import com.farmlink.report.dto.BlockItem;
import com.farmlink.report.dto.BlockMember;
import com.farmlink.report.dto.BlockSearchRequest;
import com.farmlink.report.mapper.BlockMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BlockService implements MemberBlockPolicy {

  private final BlockMapper mapper;
  private final MemberService memberService;
  private final Clock clock;

  public BlockService(BlockMapper mapper, MemberService memberService, Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.clock = clock;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean isBlocked(Long aId, Long bId) {
    return mapper.existsActiveForShare(Math.min(aId, bId), Math.max(aId, bId));
  }

  @Transactional(readOnly = true)
  public PageResponse<BlockItem> search(BlockSearchRequest request, PageRequest page) {
    List<BlockItem> content =
        mapper.search(request, page.size(), page.offset()).stream()
            .map(BlockService::toItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countSearch(request));
  }

  @Transactional
  public BlockItem release(Long blockId, ReasonRequest request, Long adminId) {
    BlockPair pair = mapper.findPairById(blockId);
    if (pair == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    memberService.lockMixed(List.of(pair.memberLowId(), pair.memberHighId()), List.of(adminId));
    if (!mapper.findByIdForUpdate(blockId).active()) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    mapper.release(blockId, now, adminId, request.reason());
    return toItem(mapper.findRowById(blockId));
  }

  private static BlockItem toItem(BlockRow row) {
    BlockMember releasedBy =
        row.releasedById() == null
            ? null
            : new BlockMember(row.releasedById(), row.releasedByName());
    return new BlockItem(
        row.id(),
        new BlockMember(row.memberLowId(), row.memberLowName()),
        new BlockMember(row.memberHighId(), row.memberHighName()),
        row.reportId(),
        row.reason(),
        new BlockMember(row.blockedById(), row.blockedByName()),
        toOffset(row.createdAt()),
        row.releasedAt() == null,
        toOffset(row.releasedAt()),
        releasedBy,
        row.releaseReason());
  }

  private static OffsetDateTime toOffset(LocalDateTime time) {
    return time == null ? null : time.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
