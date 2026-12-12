package com.farmlink.application.domain;

import java.time.LocalDate;

public record NewSchedule(LocalDate workDate, String checkinCode) {}
