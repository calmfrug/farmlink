package com.farmlink.fakea.service;

import java.util.List;

public class UncheckedLockCaller {

  private final UncheckedLockService service = new UncheckedLockService();

  public void allowed() {
    service.lock(List.of(1L));
  }

  public void notAllowed() {
    service.lock(List.of(1L));
  }

  public void checked() {
    service.lock(List.of(1L), 1L);
  }
}
