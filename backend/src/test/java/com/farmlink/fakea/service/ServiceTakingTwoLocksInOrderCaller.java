package com.farmlink.fakea.service;

import static org.mockito.Mockito.inOrder;

public class ServiceTakingTwoLocksInOrderCaller {

  void call() {
    ServiceTakingTwoLocks service = new ServiceTakingTwoLocks();
    service.change();
    inOrder(service);
  }
}
