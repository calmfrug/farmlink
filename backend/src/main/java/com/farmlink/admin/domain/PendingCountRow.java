package com.farmlink.admin.domain;

import java.time.LocalDateTime;

public record PendingCountRow(String target, int count, LocalDateTime oldestAt) {}
