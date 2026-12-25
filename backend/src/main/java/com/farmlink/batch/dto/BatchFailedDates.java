package com.farmlink.batch.dto;

import java.time.LocalDate;
import java.util.List;

public record BatchFailedDates(List<LocalDate> targetDates) {}
