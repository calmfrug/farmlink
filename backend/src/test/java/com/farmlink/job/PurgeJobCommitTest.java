package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.job.service.JobService;
import com.farmlink.support.ImageBytes;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobQuestionFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class PurgeJobCommitTest extends SpyBeansIntegrationTestBase {

  @Autowired JobService jobService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private long posterId;
  private long askerId;
  private long jobId;

  @BeforeEach
  void setUp() {
    emptyUploadDir();
  }

  @AfterEach
  void cleanUp() {
    if (jobId != 0) {
      jdbc.update("DELETE FROM job_question WHERE job_post_id = ?", jobId);
      jdbc.update("DELETE FROM job_post_file WHERE job_post_id = ?", jobId);
      jdbc.update("DELETE FROM job_post_date WHERE job_post_id = ?", jobId);
      jdbc.update("DELETE FROM job_post WHERE id = ?", jobId);
    }
    if (askerId != 0) {
      jdbc.update("DELETE FROM member WHERE id = ?", askerId);
    }
    if (posterId != 0) {
      jdbc.update("DELETE FROM member WHERE id = ?", posterId);
    }
    emptyUploadDir();
  }

  @Test
  @DisplayName("[PRV-04] clearPosts는 공고의 자유 입력·좌표·주소·사진 행·문의 답변을 지우고 사진 파일은 커밋 뒤에만 지운다")
  void clearPostsClearsContentAndDeletesFilesAfterCommit() throws IOException {
    posterId =
        MemberFixture.insert(jdbc, encoder, "purge-commit-poster@farm.com", "USER", "WITHDRAWN");
    askerId = MemberFixture.insert(jdbc, encoder, "purge-commit-asker@farm.com", "USER", "ACTIVE");
    jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 4, 1)));
    jdbc.update(
        "UPDATE job_post SET description = '상세 설명', work_detail = 'HARVEST', latitude = 36.5,"
            + " longitude = 128.5, address = '경북 안동시' WHERE id = ?",
        jobId);
    String first = UUID.randomUUID().toString();
    String second = UUID.randomUUID().toString();
    Files.write(UPLOAD_DIR.resolve(first), ImageBytes.PNG);
    Files.write(UPLOAD_DIR.resolve(first + "-thumb"), ImageBytes.PNG);
    Files.write(UPLOAD_DIR.resolve(second), ImageBytes.PNG);
    Files.write(UPLOAD_DIR.resolve(second + "-thumb"), ImageBytes.PNG);
    JobFixture.insertFile(jdbc, jobId, first);
    JobFixture.insertFile(jdbc, jobId, second);
    long questionId =
        JobQuestionFixture.insert(
            jdbc, jobId, askerId, "주차 되나요?", LocalDateTime.of(2031, 3, 2, 9, 0));
    JobQuestionFixture.answer(jdbc, questionId, LocalDateTime.of(2031, 3, 3, 9, 0));

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          List<Long> posts = jobService.lockPostsOfPoster(posterId);

          assertThat(posts).containsExactly(jobId);
          jobService.clearPosts(posts);

          assertThat(
                  jdbc.queryForObject(
                      "SELECT description FROM job_post WHERE id = ?", String.class, jobId))
              .isNull();
          assertThat(
                  jdbc.queryForObject(
                      "SELECT work_detail FROM job_post WHERE id = ?", String.class, jobId))
              .isNull();
          assertThat(
                  jdbc.queryForObject(
                      "SELECT latitude FROM job_post WHERE id = ?", BigDecimal.class, jobId))
              .isNull();
          assertThat(
                  jdbc.queryForObject(
                      "SELECT longitude FROM job_post WHERE id = ?", BigDecimal.class, jobId))
              .isNull();
          assertThat(
                  jdbc.queryForObject(
                      "SELECT address FROM job_post WHERE id = ?", String.class, jobId))
              .isEqualTo("삭제된 주소");
          assertThat(
                  jdbc.queryForObject(
                      "SELECT title FROM job_post WHERE id = ?", String.class, jobId))
              .isEqualTo("사과 수확 일손");
          assertThat(
                  jdbc.queryForObject(
                      "SELECT daily_wage FROM job_post WHERE id = ?", Integer.class, jobId))
              .isEqualTo(120000);
          assertThat(
                  jdbc.queryForObject(
                      "SELECT status FROM job_post WHERE id = ?", String.class, jobId))
              .isEqualTo("OPEN");
          assertThat(
                  jdbc.queryForObject(
                      "SELECT work_date FROM job_post_date WHERE job_post_id = ?",
                      LocalDate.class,
                      jobId))
              .isEqualTo(LocalDate.of(2031, 4, 1));
          assertThat(
                  jdbc.queryForObject(
                      "SELECT COUNT(*) FROM job_post_file WHERE job_post_id = ?",
                      Integer.class,
                      jobId))
              .isZero();
          assertThat(
                  jdbc.queryForObject(
                      "SELECT answer FROM job_question WHERE id = ?", String.class, questionId))
              .isNull();
          assertThat(
                  jdbc.queryForObject(
                      "SELECT answered_at FROM job_question WHERE id = ?",
                      LocalDateTime.class,
                      questionId))
              .isNull();
          assertThat(Files.exists(UPLOAD_DIR.resolve(first))).isTrue();
          assertThat(Files.exists(UPLOAD_DIR.resolve(first + "-thumb"))).isTrue();
          assertThat(Files.exists(UPLOAD_DIR.resolve(second))).isTrue();
          assertThat(Files.exists(UPLOAD_DIR.resolve(second + "-thumb"))).isTrue();
        });

    assertThat(Files.exists(UPLOAD_DIR.resolve(first))).isFalse();
    assertThat(Files.exists(UPLOAD_DIR.resolve(first + "-thumb"))).isFalse();
    assertThat(Files.exists(UPLOAD_DIR.resolve(second))).isFalse();
    assertThat(Files.exists(UPLOAD_DIR.resolve(second + "-thumb"))).isFalse();
  }
}
