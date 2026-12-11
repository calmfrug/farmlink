package com.farmlink.admin.dto;

public record StatsRow(
    String month,
    String regionCode,
    String regionName,
    int postedCount,
    int headcountSum,
    int acceptedCount,
    double matchRate,
    int applicationCount,
    long settlementAmount) {}
