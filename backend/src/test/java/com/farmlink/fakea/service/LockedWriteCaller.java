package com.farmlink.fakea.service;

import com.farmlink.fakea.mapper.LockedWriteMapper;
import java.util.List;

public class LockedWriteCaller {

  private final LockedWriteMapper mapper = new LockedWriteMapper();

  public void allowed() {
    mapper.findByIdsForUpdate(List.of(1L));
    mapper.updateLocked(List.of(1L));
  }

  public void withoutLock() {
    mapper.updateLocked(List.of(1L));
  }

  public void lockAfterUpdate() {
    mapper.updateLocked(List.of(1L));
    mapper.findByIdsForUpdate(List.of(1L));
  }
}
