package com.farmlink.common.web;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** multipart 한도 검증용 테스트 전용 엔드포인트. */
@RestController
class UploadProbeController {

  @PostMapping("/test/upload")
  long upload(@RequestParam("file") MultipartFile file) {
    return file.getSize();
  }
}
