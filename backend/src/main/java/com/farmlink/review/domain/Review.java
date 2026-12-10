package com.farmlink.review.domain;

import java.time.LocalDateTime;

public class Review {

  private Long id;
  private Long applicationId;
  private Long reviewerId;
  private Long revieweeId;
  private int rating;
  private String comment;
  private LocalDateTime createdAt;

  public Review() {}

  public static Review write(
      Long applicationId,
      Long reviewerId,
      Long revieweeId,
      int rating,
      String comment,
      LocalDateTime now) {
    Review review = new Review();
    review.applicationId = applicationId;
    review.reviewerId = reviewerId;
    review.revieweeId = revieweeId;
    review.rating = rating;
    review.comment = comment;
    review.createdAt = now;
    return review;
  }

  public Long getId() {
    return id;
  }

  public Long getApplicationId() {
    return applicationId;
  }

  public Long getReviewerId() {
    return reviewerId;
  }

  public Long getRevieweeId() {
    return revieweeId;
  }

  public int getRating() {
    return rating;
  }

  public String getComment() {
    return comment;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }
}
