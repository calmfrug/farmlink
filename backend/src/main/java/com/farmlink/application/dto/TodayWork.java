package com.farmlink.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record TodayWork(@Schema(nullable = true) ApplicationItem application) {}
