package com.farmlink.common.code.controller;

import com.farmlink.common.code.dto.CodeCreateRequest;
import com.farmlink.common.code.dto.CodeItem;
import com.farmlink.common.code.dto.CodeUpdateRequest;
import com.farmlink.common.code.service.CommonCodeService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CommonCodeAdminController {

  private final CommonCodeService service;

  public CommonCodeAdminController(CommonCodeService service) {
    this.service = service;
  }

  @GetMapping("/api/admin/codes/{groupCode}")
  List<CodeItem> listAll(@PathVariable String groupCode) {
    return service.listAll(groupCode);
  }

  @PostMapping("/api/admin/codes/{groupCode}")
  @ResponseStatus(HttpStatus.CREATED)
  CodeItem create(@PathVariable String groupCode, @Valid @RequestBody CodeCreateRequest request) {
    return service.create(groupCode, request);
  }

  @PatchMapping("/api/admin/codes/{groupCode}/{code}")
  CodeItem update(
      @PathVariable String groupCode,
      @PathVariable String code,
      @RequestBody CodeUpdateRequest request) {
    return service.update(groupCode, code, request);
  }
}
