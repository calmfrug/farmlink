package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.SignupLimitProperties;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class SignupLimiter {

  private final Clock clock;
  private final int dailyPerIp;
  private final Map<String, Integer> counts = new HashMap<>();
  private LocalDate day;

  public SignupLimiter(Clock clock, SignupLimitProperties properties) {
    this.clock = clock;
    this.dailyPerIp = properties.dailyPerIp();
  }

  public synchronized LocalDate acquire(String ip) {
    LocalDate today = LocalDate.now(clock);
    if (!today.equals(day)) {
      counts.clear();
      day = today;
    }
    int used = counts.getOrDefault(ip, 0);
    if (used >= dailyPerIp) {
      throw new BusinessException(ErrorCode.SIGNUP_LIMIT);
    }
    counts.put(ip, used + 1);
    return today;
  }

  public synchronized void release(String ip, LocalDate acquiredDay) {
    if (acquiredDay.equals(day)) {
      counts.computeIfPresent(ip, (key, used) -> used > 1 ? used - 1 : null);
    }
  }
}
