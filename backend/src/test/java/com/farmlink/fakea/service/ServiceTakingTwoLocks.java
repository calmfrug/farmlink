package com.farmlink.fakea.service;

public class ServiceTakingTwoLocks {

  public void change() {
    prepare();
  }

  public void changeOne() {
    lockChildForUpdate();
  }

  private void prepare() {
    lockParentForUpdate();
    lockChildForUpdate();
  }

  void lockParentForUpdate() {}

  void lockChildForUpdate() {}
}
