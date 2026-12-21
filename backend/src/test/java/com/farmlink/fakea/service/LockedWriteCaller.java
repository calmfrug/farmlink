package com.farmlink.fakea.service;

import com.farmlink.fakea.mapper.LockedWriteMapper;
import java.util.List;
import java.util.function.Consumer;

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

  public void differentTableLock() {
    mapper.findOtherForUpdate(List.of(1L));
    mapper.updateLocked(List.of(1L));
  }

  public void methodReference() {
    mapper.findByIdsForUpdate(List.of(1L));
    Consumer<List<Long>> writer = mapper::updateLocked;
    writer.accept(List.of(1L));
  }
}
