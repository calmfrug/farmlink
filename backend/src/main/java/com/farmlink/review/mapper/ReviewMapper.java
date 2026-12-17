package com.farmlink.review.mapper;

import com.farmlink.review.domain.Review;
import com.farmlink.review.domain.ReviewRow;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ReviewMapper {

  void insert(Review review);

  ReviewRow findRowById(@Param("id") Long id);

  List<ReviewRow> findReceivedRows(
      @Param("memberId") Long memberId, @Param("limit") int limit, @Param("offset") long offset);

  long countReceived(@Param("memberId") Long memberId);

  boolean existsUser(@Param("memberId") Long memberId);

  int clearCommentsByReviewer(@Param("reviewerId") Long reviewerId);
}
