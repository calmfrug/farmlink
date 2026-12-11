package com.farmlink.report.domain;

import java.time.LocalDateTime;

public class MemberBlock {

  private Long id;
  private Long memberLowId;
  private Long memberHighId;
  private Long reportId;
  private String reason;
  private Long blockedBy;
  private LocalDateTime createdAt;

  public MemberBlock() {}

  public static MemberBlock between(
      Long aId, Long bId, Long reportId, String reason, Long blockedBy, LocalDateTime now) {
    MemberBlock block = new MemberBlock();
    block.memberLowId = Math.min(aId, bId);
    block.memberHighId = Math.max(aId, bId);
    block.reportId = reportId;
    block.reason = reason;
    block.blockedBy = blockedBy;
    block.createdAt = now;
    return block;
  }

  public Long getId() {
    return id;
  }

  public Long getMemberLowId() {
    return memberLowId;
  }

  public Long getMemberHighId() {
    return memberHighId;
  }

  public Long getReportId() {
    return reportId;
  }

  public String getReason() {
    return reason;
  }

  public Long getBlockedBy() {
    return blockedBy;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }
}
