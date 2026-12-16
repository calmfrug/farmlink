package com.farmlink.member;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("farmlink.login-lock")
public record LoginLockProperties(int maxFailures, Duration duration) {}
