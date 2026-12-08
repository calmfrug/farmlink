package com.farmlink.common.code.controller;

import com.farmlink.common.code.dto.CodeItem;
import com.farmlink.common.code.service.CommonCodeService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CommonCodeController {

  private final CommonCodeService service;

  public CommonCodeController(CommonCodeService service) {
    this.service = service;
  }

  @GetMapping("/api/codes/{groupCode}")
  List<CodeItem> listCodes(@PathVariable String groupCode) {
    return service.listActive(groupCode);
  }
}
