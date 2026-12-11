package com.farmlink.report.domain;

public record ReportLock(Long id, Long reporterId, Long targetId, ReportStatus status) {}
