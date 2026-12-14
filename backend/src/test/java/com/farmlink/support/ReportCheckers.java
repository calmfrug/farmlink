package com.farmlink.support;

import com.farmlink.job.service.ReportedJobChecker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

public final class ReportCheckers {

  private ReportCheckers() {}

  public static ObjectProvider<ReportedJobChecker> none() {
    return new StaticListableBeanFactory().getBeanProvider(ReportedJobChecker.class);
  }
}
