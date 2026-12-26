package com.farmlink.application.domain;

import java.time.LocalDate;

public record PendingDateRow(Long jobPostId, LocalDate workDate, int count) {}
