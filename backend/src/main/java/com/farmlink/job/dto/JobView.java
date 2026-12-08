package com.farmlink.job.dto;

import com.farmlink.job.domain.JobStatus;
import java.time.LocalDate;

public record JobView(
    Long id, Long posterId, JobStatus status, LocalDate firstWorkDate, LocalDate lastWorkDate) {}
