package com.farmlink.fakea.service;

public class PremiseGuardedService {

  public void guarded() {}

  void selfCall() {
    guarded();
  }
}
