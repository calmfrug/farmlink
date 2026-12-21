package com.farmlink.fakea.mapper;

import java.util.List;

public class LockedWriteMapper {

  public List<Long> findByIdsForUpdate(List<Long> ids) {
    return ids;
  }

  public List<Long> findOtherForUpdate(List<Long> ids) {
    return ids;
  }

  public void updateLocked(List<Long> ids) {}
}
