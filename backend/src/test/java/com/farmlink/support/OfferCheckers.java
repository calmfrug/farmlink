package com.farmlink.support;

import com.farmlink.job.service.OfferActivityChecker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

public final class OfferCheckers {

  private OfferCheckers() {}

  public static ObjectProvider<OfferActivityChecker> none() {
    return new StaticListableBeanFactory().getBeanProvider(OfferActivityChecker.class);
  }
}
