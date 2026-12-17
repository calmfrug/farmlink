package com.farmlink.review;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.review.service.ReviewService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReviewFixture;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PurgeReviewServiceTest extends IntegrationTestBase {

  @Autowired ReviewService reviewService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName(
      "[PRV-04] clearCommentsBy는 그 회원이 쓴 평가의 comment만 NULL로 바꾸고 받은 평가의 rating과 comment는 그대로다")
  void clearCommentsNullsOnlyWrittenCommentsAndKeepsRatings() {
    long poster =
        MemberFixture.insert(jdbc, encoder, "purge-review-poster@farm.com", "USER", "ACTIVE");
    long worker =
        MemberFixture.insert(jdbc, encoder, "purge-review-worker@farm.com", "USER", "WITHDRAWN");
    long jobId = JobFixture.insert(jdbc, poster, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, worker, "COMPLETED");
    long written =
        ReviewFixture.insert(
            jdbc, applicationId, worker, poster, 4, LocalDateTime.of(2031, 3, 21, 9, 0));
    long received =
        ReviewFixture.insert(
            jdbc, applicationId, poster, worker, 5, LocalDateTime.of(2031, 3, 21, 10, 0));

    reviewService.clearCommentsBy(worker);

    assertThat(commentOf(written)).isNull();
    assertThat(ratingOf(written)).isEqualTo(4);
    assertThat(commentOf(received)).isEqualTo("좋았습니다.");
    assertThat(ratingOf(received)).isEqualTo(5);
  }

  private String commentOf(long reviewId) {
    return jdbc.queryForObject("SELECT comment FROM review WHERE id = ?", String.class, reviewId);
  }

  private int ratingOf(long reviewId) {
    return jdbc.queryForObject("SELECT rating FROM review WHERE id = ?", Integer.class, reviewId);
  }
}
