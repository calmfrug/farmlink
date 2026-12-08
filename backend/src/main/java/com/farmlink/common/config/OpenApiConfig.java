package com.farmlink.common.config;

import com.farmlink.common.security.LoginMember;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

  // default-flat-param-object가 켜져 있어 인증 주체 record의 필드가 query 파라미터로 펼쳐진다.
  static {
    SpringDocUtils.getConfig().addRequestWrapperToIgnore(LoginMember.class);
  }
}
