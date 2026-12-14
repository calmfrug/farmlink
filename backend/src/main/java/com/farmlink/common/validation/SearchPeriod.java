package com.farmlink.common.validation;

import java.time.LocalDate;

public interface SearchPeriod {

  LocalDate dateFrom();

  LocalDate dateTo();
}
