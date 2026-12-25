package com.farmlink.fakea.mapper;

import java.util.List;

public class LockedWriteMapper {

  public List<Long> findByIdsForUpdate(List<Long> ids) {
    return ids;
  }

  public List<Long> findOtherForUpdate(List<Long> ids) {
    return ids;
  }

  public int updateLocked(List<Long> ids) {
    return ids.size();
  }

  public int updateTwiceLocked(List<Long> ids) {
    return ids.size();
  }

  public int deleteByIds(List<Long> ids) {
    return ids.size();
  }

  public int markByIds(List<Long> ids) {
    return ids.size();
  }

  public void voidReturnLocked(List<Long> ids) {}
}
