package com.farmlink.fakea.service;

public class ServiceDelegatingDenial {

  private final ServiceDenying denying;

  public ServiceDelegatingDenial(ServiceDenying denying) {
    this.denying = denying;
  }

  public void edit(long ownerId, long actorId) {
    denying.requireOwner(ownerId, actorId);
  }
}
