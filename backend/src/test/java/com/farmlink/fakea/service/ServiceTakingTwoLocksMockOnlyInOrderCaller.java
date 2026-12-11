package com.farmlink.fakea.service;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import org.mockito.InOrder;

public class ServiceTakingTwoLocksMockOnlyInOrderCaller {

  void call() {
    ServiceTakingTwoLocks service = mock(ServiceTakingTwoLocks.class);
    InOrder order = inOrder(service);
    order.verify(service).lockParentForUpdate();
    order.verify(service).change();
  }
}
