package com.farmlink.common.file;

/** 저장 결과. contentType은 요청 헤더가 아니라 시그니처로 판정한 값이다. */
public record StoredFile(
    String originalName, String storedName, String contentType, long sizeBytes) {}
