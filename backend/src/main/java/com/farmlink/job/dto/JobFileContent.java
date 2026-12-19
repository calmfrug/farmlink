package com.farmlink.job.dto;

import org.springframework.core.io.Resource;

public record JobFileContent(Resource resource, String contentType, String etag) {}
