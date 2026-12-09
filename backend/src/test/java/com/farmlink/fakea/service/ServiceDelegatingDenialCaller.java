package com.farmlink.fakea.service;

public class ServiceDelegatingDenialCaller {

  void call(ServiceDenying denying) {
    new ServiceDelegatingDenial(denying).edit(1L, 2L);
  }
}
