package com.farmlink.fakea.service;

import java.util.List;

public class PremiseMethodReferenceCaller {

  void call() {
    PremiseGuardedService service = new PremiseGuardedService();
    List.of(1, 2).forEach(ignored -> {});
    Runnable guarded = service::guarded;
    guarded.run();
  }
}
