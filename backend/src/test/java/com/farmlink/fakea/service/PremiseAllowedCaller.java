package com.farmlink.fakea.service;

public class PremiseAllowedCaller {

  void call() {
    new PremiseGuardedService().guarded();
  }

  public static class Inner {
    void call() {
      new PremiseGuardedService().guarded();
    }
  }
}
