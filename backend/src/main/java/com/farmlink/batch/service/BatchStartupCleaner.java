package com.farmlink.batch.service;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Service;

@Service
public class BatchStartupCleaner implements SmartInitializingSingleton {

  @Override
  public void afterSingletonsInstantiated() {}
}
