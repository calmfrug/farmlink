package com.farmlink.fakea.service;

import com.farmlink.fakea.mapper.FakeLockMapper;

public class LockingService {

  private final FakeLockMapper mapper;

  public LockingService(FakeLockMapper mapper) {
    this.mapper = mapper;
  }

  public void change(long id) {
    load(id);
  }

  private void load(long id) {
    mapper.findByIdForShare(id);
  }
}
