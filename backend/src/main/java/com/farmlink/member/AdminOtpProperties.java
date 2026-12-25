package com.farmlink.member;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("farmlink.admin")
public record AdminOtpProperties(@DefaultValue("true") boolean otpRequired) {}
