package com.farmlink.report.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.security.LoginMember;
import com.farmlink.report.dto.BlockItem;
import com.farmlink.report.dto.BlockSearchRequest;
import com.farmlink.report.service.BlockService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BlockAdminController {

  private final BlockService blockService;

  public BlockAdminController(BlockService blockService) {
    this.blockService = blockService;
  }

  @GetMapping("/api/admin/blocks")
  PageResponse<BlockItem> search(BlockSearchRequest request, @Valid PageRequest page) {
    return blockService.search(request, page);
  }

  @PostMapping("/api/admin/blocks/{id}/release")
  BlockItem release(
      @PathVariable Long id,
      @Valid @RequestBody ReasonRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return blockService.release(id, request, login.id());
  }
}
