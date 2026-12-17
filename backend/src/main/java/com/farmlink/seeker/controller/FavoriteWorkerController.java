package com.farmlink.seeker.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.seeker.dto.FavoriteState;
import com.farmlink.seeker.dto.FavoriteWorkerAddRequest;
import com.farmlink.seeker.dto.FavoriteWorkerItem;
import com.farmlink.seeker.dto.JobOfferItem;
import com.farmlink.seeker.dto.JobOfferRequest;
import com.farmlink.seeker.service.FavoriteWorkerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FavoriteWorkerController {

  private final FavoriteWorkerService favoriteWorkerService;

  public FavoriteWorkerController(FavoriteWorkerService favoriteWorkerService) {
    this.favoriteWorkerService = favoriteWorkerService;
  }

  @GetMapping("/api/favorite-workers")
  PageResponse<FavoriteWorkerItem> list(
      @AuthenticationPrincipal LoginMember login, @Valid PageRequest page) {
    return favoriteWorkerService.list(login.id(), page);
  }

  @GetMapping("/api/favorite-workers/{workerId:\\d+}/state")
  FavoriteState state(@PathVariable Long workerId, @AuthenticationPrincipal LoginMember login) {
    return favoriteWorkerService.getState(login.id(), workerId);
  }

  @PostMapping("/api/favorite-workers")
  @ResponseStatus(HttpStatus.CREATED)
  FavoriteWorkerItem add(
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody FavoriteWorkerAddRequest request) {
    return favoriteWorkerService.add(login.id(), request.workerId());
  }

  @PostMapping("/api/favorite-workers/{workerId:\\d+}/offers")
  @ResponseStatus(HttpStatus.CREATED)
  JobOfferItem offer(
      @PathVariable Long workerId,
      @AuthenticationPrincipal LoginMember login,
      @Valid @RequestBody JobOfferRequest request) {
    return favoriteWorkerService.offer(workerId, login.id(), request);
  }

  @DeleteMapping("/api/favorite-workers/{workerId:\\d+}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void remove(@PathVariable Long workerId, @AuthenticationPrincipal LoginMember login) {
    favoriteWorkerService.remove(login.id(), workerId);
  }
}
