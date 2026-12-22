package com.farmlink.job.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record JobScanEndRow(
    long id, LocalDateTime createdAt, int dailyWage, LocalDate firstWorkDate) {}
