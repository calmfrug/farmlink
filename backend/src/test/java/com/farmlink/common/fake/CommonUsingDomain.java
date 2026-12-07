package com.farmlink.common.fake;

import com.farmlink.fakea.service.FakeAService;

/** 위반 샘플: common이 도메인 패키지에 의존한다. */
public class CommonUsingDomain {
  FakeAService service;
}
