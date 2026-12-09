package com.farmlink.fakea.service;

public class PremiseOtherCaller {

  void call() {
    new PremiseGuardedService().guarded();
  }
}
