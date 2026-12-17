package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.seeker.service.JobOfferService;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PurgeSeekerServiceTest extends IntegrationTestBase {

  @Autowired SeekerPostService seekerPostService;
  @Autowired JobOfferService jobOfferService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName("[PRV-04] clearIntroOf는 그 회원의 구직 글 intro만 NULL로 바꾼다")
  void clearIntroNullsOnlyMembersIntro() {
    long target = MemberFixture.insert(jdbc, encoder, "purge-intro@farm.com", "USER", "WITHDRAWN");
    long other =
        MemberFixture.insert(jdbc, encoder, "purge-intro-other@farm.com", "USER", "ACTIVE");
    long mine =
        SeekerPostFixture.insert(
            jdbc,
            target,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 3, 12)));
    long theirs =
        SeekerPostFixture.insert(
            jdbc,
            other,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 3, 12)));

    seekerPostService.clearIntroOf(target);

    assertThat(introOf(mine)).isNull();
    assertThat(introOf(theirs)).isEqualTo("사과 수확 경험이 3년 있어요.");
  }

  @Test
  @DisplayName("[PRV-04] clearMessagesOf는 그 구인자가 보낸 제안의 message만 NULL로 바꾸고 제안 상태와 날짜 행은 그대로다")
  void clearMessagesNullsOnlyPosterMessages() {
    long targetPoster =
        MemberFixture.insert(jdbc, encoder, "purge-offer-poster@farm.com", "USER", "WITHDRAWN");
    long otherPoster =
        MemberFixture.insert(jdbc, encoder, "purge-offer-other@farm.com", "USER", "ACTIVE");
    long worker =
        MemberFixture.insert(jdbc, encoder, "purge-offer-worker@farm.com", "USER", "ACTIVE");
    long firstJob = JobFixture.insert(jdbc, targetPoster, "OPEN");
    long secondJob = JobFixture.insert(jdbc, targetPoster, "OPEN");
    long otherJob = JobFixture.insert(jdbc, otherPoster, "OPEN");
    long seekerPost =
        SeekerPostFixture.insert(
            jdbc,
            worker,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 3, 12)));
    long offered =
        JobOfferFixture.insert(jdbc, firstJob, seekerPost, targetPoster, worker, "OFFERED");
    long accepted =
        JobOfferFixture.insert(jdbc, secondJob, seekerPost, targetPoster, worker, "ACCEPTED");
    long otherOffer =
        JobOfferFixture.insert(jdbc, otherJob, seekerPost, otherPoster, worker, "OFFERED");
    LocalDateTime acceptedOfferedAt = offeredAtOf(accepted);
    LocalDateTime acceptedRespondedAt = respondedAtOf(accepted);
    int acceptedDates = offerDateCount(accepted);

    jobOfferService.clearMessagesOf(targetPoster);

    assertThat(messageOf(offered)).isNull();
    assertThat(statusOf(offered)).isEqualTo("OFFERED");
    assertThat(offeredAtOf(offered)).isNotNull();
    assertThat(messageOf(accepted)).isNull();
    assertThat(statusOf(accepted)).isEqualTo("ACCEPTED");
    assertThat(offeredAtOf(accepted)).isEqualTo(acceptedOfferedAt);
    assertThat(respondedAtOf(accepted)).isEqualTo(acceptedRespondedAt);
    assertThat(offerDateCount(accepted)).isEqualTo(acceptedDates);
    assertThat(messageOf(otherOffer)).isEqualTo("함께 일해 주세요.");
    assertThat(statusOf(otherOffer)).isEqualTo("OFFERED");
  }

  private String introOf(long postId) {
    return jdbc.queryForObject("SELECT intro FROM seeker_post WHERE id = ?", String.class, postId);
  }

  private String messageOf(long offerId) {
    return jdbc.queryForObject("SELECT message FROM job_offer WHERE id = ?", String.class, offerId);
  }

  private String statusOf(long offerId) {
    return jdbc.queryForObject("SELECT status FROM job_offer WHERE id = ?", String.class, offerId);
  }

  private LocalDateTime offeredAtOf(long offerId) {
    return jdbc.queryForObject(
        "SELECT offered_at FROM job_offer WHERE id = ?", LocalDateTime.class, offerId);
  }

  private LocalDateTime respondedAtOf(long offerId) {
    return jdbc.queryForObject(
        "SELECT responded_at FROM job_offer WHERE id = ?", LocalDateTime.class, offerId);
  }

  private int offerDateCount(long offerId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_offer_date WHERE offer_id = ?", Integer.class, offerId);
  }
}
