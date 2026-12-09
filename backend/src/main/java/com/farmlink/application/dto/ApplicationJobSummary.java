package com.farmlink.application.dto;

import com.farmlink.job.domain.JobStatus;
import java.time.LocalDate;

public record ApplicationJobSummary(
    Long id,
    String title,
    JobStatus status,
    LocalDate firstWorkDate,
    LocalDate lastWorkDate,
    int dailyWage) {}
