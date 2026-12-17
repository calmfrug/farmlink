package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.farmlink.job.service.JobService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobQuestionFixture;
import com.farmlink.support.MemberFixture;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PurgeJobServiceTest extends IntegrationTestBase {

  @Autowired JobService jobService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName("[PRV-04] 공고가 없는 회원의 lockPostsOfPoster는 빈 목록이고 clearPosts는 오류 없이 다른 회원의 공고를 그대로 둔다")
  void noPostsDoesNothing() {
    long member = MemberFixture.insert(jdbc, encoder, "purge-nopost@farm.com", "USER", "WITHDRAWN");
    long other =
        MemberFixture.insert(jdbc, encoder, "purge-nopost-other@farm.com", "USER", "ACTIVE");
    long jobId = JobFixture.insert(jdbc, other, "OPEN");
    jdbc.update(
        "UPDATE job_post SET description = '설명', work_detail = 'HARVEST', latitude = 36.5,"
            + " longitude = 128.5, address = '경북 안동시' WHERE id = ?",
        jobId);

    List<Long> posts = jobService.lockPostsOfPoster(member);

    assertThat(posts).isEmpty();
    assertThatCode(() -> jobService.clearPosts(posts)).doesNotThrowAnyException();
    assertThat(
            jdbc.queryForObject("SELECT address FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("경북 안동시");
    assertThat(
            jdbc.queryForObject(
                "SELECT description FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("설명");
    assertThat(
            jdbc.queryForObject(
                "SELECT work_detail FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("HARVEST");
    assertThat(
            jdbc.queryForObject(
                "SELECT latitude FROM job_post WHERE id = ?", BigDecimal.class, jobId))
        .isNotNull();
  }

  @Test
  @DisplayName("[PRV-04] clearPosts는 다른 구인자의 공고 내용·사진 행·문의 답변을 그대로 둔다")
  void clearPostsKeepsOtherPostersRows() {
    long member = MemberFixture.insert(jdbc, encoder, "purge-post@farm.com", "USER", "WITHDRAWN");
    long other = MemberFixture.insert(jdbc, encoder, "purge-post-other@farm.com", "USER", "ACTIVE");
    long mine = answeredJobWithPhoto(member, other, "purge-mine");
    long theirs = answeredJobWithPhoto(other, member, "purge-theirs");

    jobService.clearPosts(jobService.lockPostsOfPoster(member));

    assertThat(addressOf(mine)).isEqualTo("삭제된 주소");
    assertThat(photosOf(mine)).isZero();
    assertThat(answersOf(mine)).isZero();
    assertThat(addressOf(theirs)).isEqualTo("경북 안동시");
    assertThat(photosOf(theirs)).isEqualTo(1);
    assertThat(answersOf(theirs)).isEqualTo(1);
  }

  @Test
  @DisplayName("[PRV-04] clearQuestionsOf는 그 회원이 쓴 문의 content만 \"삭제된 문의입니다\"로 바꾼다")
  void clearQuestionsReplacesOnlyMembersContent() {
    long asker = MemberFixture.insert(jdbc, encoder, "purge-asker@farm.com", "USER", "WITHDRAWN");
    long other =
        MemberFixture.insert(jdbc, encoder, "purge-asker-other@farm.com", "USER", "ACTIVE");
    long poster =
        MemberFixture.insert(jdbc, encoder, "purge-asker-poster@farm.com", "USER", "ACTIVE");
    long jobId = JobFixture.insert(jdbc, poster, "OPEN");
    long mine =
        JobQuestionFixture.insert(
            jdbc, jobId, asker, "주차할 수 있나요?", LocalDateTime.of(2031, 3, 2, 9, 0));
    long theirs =
        JobQuestionFixture.insert(
            jdbc, jobId, other, "몇 시까지 하나요?", LocalDateTime.of(2031, 3, 2, 10, 0));

    jobService.clearQuestionsOf(asker);

    assertThat(contentOf(mine)).isEqualTo("삭제된 문의입니다");
    assertThat(contentOf(theirs)).isEqualTo("몇 시까지 하나요?");
  }

  private long answeredJobWithPhoto(long posterId, long askerId, String storedName) {
    long jobId = JobFixture.insert(jdbc, posterId, "COMPLETED");
    jdbc.update("UPDATE job_post SET address = '경북 안동시' WHERE id = ?", jobId);
    JobFixture.insertFile(jdbc, jobId, storedName);
    long questionId =
        JobQuestionFixture.insert(
            jdbc, jobId, askerId, "주차할 수 있나요?", LocalDateTime.of(2031, 3, 2, 9, 0));
    JobQuestionFixture.answer(jdbc, questionId, LocalDateTime.of(2031, 3, 3, 9, 0));
    return jobId;
  }

  private String addressOf(long jobId) {
    return jdbc.queryForObject("SELECT address FROM job_post WHERE id = ?", String.class, jobId);
  }

  private int photosOf(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_post_file WHERE job_post_id = ?", Integer.class, jobId);
  }

  private int answersOf(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(answer) FROM job_question WHERE job_post_id = ?", Integer.class, jobId);
  }

  private String contentOf(long questionId) {
    return jdbc.queryForObject(
        "SELECT content FROM job_question WHERE id = ?", String.class, questionId);
  }
}
