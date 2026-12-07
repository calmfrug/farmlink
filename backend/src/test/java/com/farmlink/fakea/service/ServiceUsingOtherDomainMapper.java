package com.farmlink.fakea.service;

import com.farmlink.fakeb.mapper.FakeBMapper;

/** 위반 샘플: 한 도메인 service가 다른 도메인 mapper에 의존한다. */
public class ServiceUsingOtherDomainMapper {
  FakeBMapper mapper;
}
