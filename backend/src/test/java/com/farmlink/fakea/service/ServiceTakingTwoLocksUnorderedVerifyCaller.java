package com.farmlink.fakea.service;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

public class ServiceTakingTwoLocksUnorderedVerifyCaller {

  void call() {
    ServiceTakingTwoLocks service = spy(new ServiceTakingTwoLocks());
    service.change();
    verify(service).lockParentForUpdate();
    verify(service).lockChildForUpdate();
    inOrder(service);
  }
}
