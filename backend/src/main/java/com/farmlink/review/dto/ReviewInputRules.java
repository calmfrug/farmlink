package com.farmlink.review.dto;

public final class ReviewInputRules {

  public static final int RATING_MIN = 1;
  public static final int RATING_MAX = 5;
  public static final String RATING_MESSAGE = "별점을 골라 주세요.";

  public static final int COMMENT_MAX = 500;
  public static final String COMMENT_MESSAGE = "평가 내용은 500자 이하로 입력해 주세요.";

  private ReviewInputRules() {}
}
