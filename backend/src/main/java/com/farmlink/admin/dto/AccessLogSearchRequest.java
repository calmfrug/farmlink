package com.farmlink.admin.dto;

import com.farmlink.admin.domain.AccessAction;

public record AccessLogSearchRequest(AccessAction action, Long adminId) {}
