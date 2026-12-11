package com.farmlink.fakea.service;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.spy;

import org.mockito.InOrder;

public class ServiceTakingTwoLocksSameLockTwiceCaller {

  void call() {
    ServiceTakingTwoLocks service = spy(new ServiceTakingTwoLocks());
    service.change();
    InOrder order = inOrder(service);
    order.verify(service).lockChildForUpdate();
    order.verify(service).lockChildForUpdate();
  }
}
