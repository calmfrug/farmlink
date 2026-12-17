package com.farmlink.seeker.domain;

import java.time.LocalDateTime;

public class FavoriteWorker {

  private Long id;
  private Long posterId;
  private Long workerId;
  private LocalDateTime createdAt;

  public FavoriteWorker() {}

  public static FavoriteWorker of(Long posterId, Long workerId, LocalDateTime now) {
    FavoriteWorker favorite = new FavoriteWorker();
    favorite.posterId = posterId;
    favorite.workerId = workerId;
    favorite.createdAt = now;
    return favorite;
  }

  public Long getId() {
    return id;
  }

  public Long getPosterId() {
    return posterId;
  }

  public Long getWorkerId() {
    return workerId;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }
}
