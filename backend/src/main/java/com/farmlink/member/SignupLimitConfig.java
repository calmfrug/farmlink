package com.farmlink.member;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SignupLimitProperties.class)
public class SignupLimitConfig {}
