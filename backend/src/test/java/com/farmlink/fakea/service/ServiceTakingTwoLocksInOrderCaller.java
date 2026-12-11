package com.farmlink.fakea.service;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.spy;

import org.mockito.InOrder;

public class ServiceTakingTwoLocksInOrderCaller {

  void call() {
    ServiceTakingTwoLocks service = spy(new ServiceTakingTwoLocks());
    service.change();
    InOrder order = inOrder(service);
    order.verify(service).lockParentForUpdate();
    order.verify(service).lockChildForUpdate();
  }
}
