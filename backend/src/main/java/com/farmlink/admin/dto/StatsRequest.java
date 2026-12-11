package com.farmlink.admin.dto;

import java.time.LocalDate;

public record StatsRequest(LocalDate from, LocalDate to, String regionCode) {}
