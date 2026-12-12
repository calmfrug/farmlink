package com.farmlink.common.validation;

import java.time.LocalDate;

public interface DatePeriod {

  LocalDate from();

  LocalDate to();
}
