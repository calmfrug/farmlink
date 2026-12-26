package com.farmlink.job.dto;

import com.farmlink.job.domain.JobSort;
import java.math.BigDecimal;

public interface BasePointSearch {

  BigDecimal lat();

  BigDecimal lng();

  Integer radiusKm();

  default JobSort sort() {
    return null;
  }
}
