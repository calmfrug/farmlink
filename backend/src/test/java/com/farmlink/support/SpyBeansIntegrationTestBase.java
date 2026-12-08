package com.farmlink.support;

import com.farmlink.common.security.MemberSessionExpirer;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

public abstract class SpyBeansIntegrationTestBase extends IntegrationTestBase {

  @MockitoSpyBean protected PasswordEncoder passwordEncoder;
  @MockitoSpyBean protected MemberSessionExpirer expirer;
}
