package com.farmlink.common.code.controller;

import com.farmlink.common.code.dto.CodeItem;
import com.farmlink.common.code.service.CommonCodeService;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CommonCodeController {

  private static final CacheControl KEPT =
      CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate();

  private final CommonCodeService service;

  public CommonCodeController(CommonCodeService service) {
    this.service = service;
  }

  @GetMapping("/api/codes/{groupCode}")
  List<CodeItem> listCodes(@PathVariable String groupCode, HttpServletResponse response) {
    List<CodeItem> codes = service.listActive(groupCode);
    response.setHeader(HttpHeaders.CACHE_CONTROL, KEPT.getHeaderValue());
    return codes;
  }
}
