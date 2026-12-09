package com.farmlink.settlement.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.settlement.domain.SettlementRole;
import com.farmlink.settlement.domain.SettlementStatus;
import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.service.SettlementService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SettlementController {

  private final SettlementService settlementService;

  public SettlementController(SettlementService settlementService) {
    this.settlementService = settlementService;
  }

  @GetMapping("/api/settlements")
  PageResponse<SettlementItem> list(
      @AuthenticationPrincipal LoginMember login,
      @RequestParam("as") SettlementRole role,
      @RequestParam(required = false) SettlementStatus status,
      @Valid PageRequest page) {
    return settlementService.list(login.id(), role, status, page);
  }

  @PostMapping("/api/settlements/{id:\\d+}/paid")
  SettlementItem markPaid(@PathVariable Long id, @AuthenticationPrincipal LoginMember login) {
    return settlementService.markPaid(id, login.id());
  }
}
