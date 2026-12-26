package com.farmlink.job.domain;

import java.time.LocalDate;

public record OpenDateRow(Long jobPostId, String title, LocalDate workDate) {}
