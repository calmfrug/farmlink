package com.farmlink.fakea.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;

public class ServiceDenying {

  public void requireOwner(long ownerId, long actorId) {
    if (ownerId != actorId) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
  }

  public String name() {
    return "fake";
  }
}
