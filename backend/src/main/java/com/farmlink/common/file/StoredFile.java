package com.farmlink.common.file;

public record StoredFile(
    String originalName, String storedName, String contentType, long sizeBytes) {}
