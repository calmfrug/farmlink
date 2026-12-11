package com.farmlink.admin.dto;

public record StatsRow(
    String month,
    String regionCode,
    String regionName,
    int postedCount,
    int headcountSum,
    int acceptedCount,
    Double matchRate,
    int applicationCount,
    long settlementAmount) {}
