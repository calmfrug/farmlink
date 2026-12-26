package com.farmlink.job.domain;

import java.time.LocalDate;

public record JobDateSlotRow(
    Long jobPostId, LocalDate workDate, int acceptedCount, int remaining) {}
