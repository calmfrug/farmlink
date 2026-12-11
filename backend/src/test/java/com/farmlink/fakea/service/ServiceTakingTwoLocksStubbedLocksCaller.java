package com.farmlink.fakea.service;

import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.spy;

import org.mockito.InOrder;

public class ServiceTakingTwoLocksStubbedLocksCaller {

  void call() {
    ServiceTakingTwoLocks service = spy(new ServiceTakingTwoLocks());
    doNothing().when(service).lockParentForUpdate();
    doNothing().when(service).lockChildForUpdate();
    service.change();
    InOrder order = inOrder(service);
    order.verify(service).changeOne();
  }
}
