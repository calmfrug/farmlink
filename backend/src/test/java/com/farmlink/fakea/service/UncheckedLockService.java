package com.farmlink.fakea.service;

import java.util.List;

public class UncheckedLockService {

  public void lock(List<Long> ids) {}

  public List<Long> lock(List<Long> ids, Long activeId) {
    return ids;
  }
}
