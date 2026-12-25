package com.farmlink.notification.domain;

import java.time.LocalDateTime;

public record DueOutboxRow(Long id, LocalDateTime nextAttemptAt) {}
