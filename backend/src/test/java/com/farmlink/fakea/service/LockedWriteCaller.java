package com.farmlink.fakea.service;

import com.farmlink.common.sql.LockedRows;
import com.farmlink.fakea.mapper.LockedWriteMapper;
import java.util.List;
import java.util.function.Consumer;

public class LockedWriteCaller {

  private final LockedWriteMapper mapper = new LockedWriteMapper();

  public void allowed() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    int updated = mapper.updateLocked(ids);
    LockedRows.requireAll(ids, updated);
  }

  public void allowedTwoCalls() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    int first = mapper.updateLocked(ids);
    LockedRows.requireAll(ids, first);
    int second = mapper.updateTwiceLocked(ids);
    LockedRows.requireAll(ids, second);
  }

  public void allowedJoinedWrites() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    int deleted = mapper.deleteByIds(ids);
    LockedRows.requireAll(ids, deleted);
    int marked = mapper.markByIds(ids);
    LockedRows.requireAll(ids, marked);
  }

  public void joinedDeleteWithoutLock() {
    List<Long> ids = List.of(1L);
    int deleted = mapper.deleteByIds(ids);
    LockedRows.requireAll(ids, deleted);
  }

  public void joinedUpdateWithoutLock() {
    List<Long> ids = List.of(1L);
    int marked = mapper.markByIds(ids);
    LockedRows.requireAll(ids, marked);
  }

  public void withoutLock() {
    List<Long> ids = List.of(1L);
    int updated = mapper.updateLocked(ids);
    LockedRows.requireAll(ids, updated);
  }

  public void lockAfterUpdate() {
    List<Long> ids = List.of(1L);
    int updated = mapper.updateLocked(ids);
    mapper.findByIdsForUpdate(ids);
    LockedRows.requireAll(ids, updated);
  }

  public void differentTableLock() {
    List<Long> ids = List.of(1L);
    mapper.findOtherForUpdate(ids);
    int updated = mapper.updateLocked(ids);
    LockedRows.requireAll(ids, updated);
  }

  public void methodReference() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    Consumer<List<Long>> writer = mapper::updateLocked;
    writer.accept(ids);
    LockedRows.requireAll(ids, 1);
  }

  public void missingConfirm() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    mapper.updateLocked(ids);
  }

  public void confirmBefore() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    LockedRows.requireAll(ids, 1);
    mapper.updateLocked(ids);
  }

  public void twoCallsOneConfirm() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    int first = mapper.updateLocked(ids);
    int second = mapper.updateTwiceLocked(ids);
    LockedRows.requireAll(ids, first + second);
  }

  public void confirmBeforeTwoCalls() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    LockedRows.requireAll(ids, 1);
    int first = mapper.updateLocked(ids);
    int second = mapper.updateTwiceLocked(ids);
    LockedRows.requireAll(ids, first + second);
  }

  public void twoCallsThenTwoConfirms() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    int first = mapper.updateLocked(ids);
    int second = mapper.updateTwiceLocked(ids);
    LockedRows.requireAll(ids, first);
    LockedRows.requireAll(ids, second);
  }

  public void voidReturn() {
    List<Long> ids = List.of(1L);
    mapper.findByIdsForUpdate(ids);
    mapper.voidReturnLocked(ids);
    LockedRows.requireAll(ids, 1);
  }
}
