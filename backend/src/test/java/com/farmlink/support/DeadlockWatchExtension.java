package com.farmlink.support;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

public class DeadlockWatchExtension implements BeforeEachCallback, AfterEachCallback {

  @Override
  public void beforeEach(ExtensionContext context) {
    DeadlockWatch.clear();
  }

  @Override
  public void afterEach(ExtensionContext context) {
    DeadlockWatch.failIfAny();
  }
}
