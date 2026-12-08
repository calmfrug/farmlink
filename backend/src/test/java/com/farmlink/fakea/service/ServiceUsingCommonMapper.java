package com.farmlink.fakea.service;

import com.farmlink.common.fake.mapper.FakeCommonMapper;

/** 위반 샘플: 도메인 service가 common의 mapper에 의존한다. */
public class ServiceUsingCommonMapper {
  FakeCommonMapper mapper;
}
