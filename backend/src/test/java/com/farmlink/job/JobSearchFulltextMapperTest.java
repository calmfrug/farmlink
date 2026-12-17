package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.job.domain.JobSummaryRow;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class JobSearchFulltextMapperTest extends IntegrationTestBase {

  private static final String KEYWORD = "사과 수확";
  private static final String PHRASE = "\"사과 수확\"";
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final String ORDER_BY = "j.created_at DESC, j.id DESC";

  @Autowired JobMapper mapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;

  @BeforeEach
  void setUp() {
    posterId = MemberFixture.insert(jdbc, encoder, "ftm-poster@farm.com", "USER", "ACTIVE");
    insertJob("사과 수확 일손", null, null);
    insertJob("일손 모집", "사과 수확 품종", null);
    insertJob("일손 모집", null, "사과 수확");
    insertJob("사과밭 일손", "사과", null);
    insertJob("배 수확 일손", null, "사과밭");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email = 'ftm-poster@farm.com'");
  }

  @Test
  @DisplayName(
      "[JOB-03] 같은 데이터에서 같은 2자 이상 낱말 검색어를 FULLTEXT 조건과 LIKE 조건으로 부르면 all·title·content 모두 목록 id 순서와 건수가 같다")
  void fulltextAndLikeReturnSameResults() {
    for (String searchType : List.of("all", "title", "content")) {
      List<Long> fulltextIds = search(searchType, PHRASE);
      long fulltextCount = count(searchType, PHRASE);
      List<Long> likeIds = search(searchType, null);
      long likeCount = count(searchType, null);

      assertThat(fulltextIds).as(searchType).isNotEmpty();
      assertThat(fulltextIds).as(searchType).isEqualTo(likeIds);
      assertThat(fulltextCount).as(searchType).isEqualTo(fulltextIds.size());
      assertThat(likeCount).as(searchType).isEqualTo(fulltextCount);
    }
  }

  private List<Long> search(String searchType, String fulltextPhrase) {
    return mapper
        .search(
            KEYWORD,
            fulltextPhrase,
            searchType,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            ORDER_BY,
            TODAY,
            100,
            0L)
        .stream()
        .map(JobSummaryRow::id)
        .toList();
  }

  private long count(String searchType, String fulltextPhrase) {
    return mapper.countSearch(
        KEYWORD, fulltextPhrase, searchType, null, null, null, null, null, null, null, null);
  }

  private void insertJob(String title, String description, String workDetail) {
    long id =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 4, 1)));
    jdbc.update(
        "UPDATE job_post SET title = ?, description = ?, work_detail = ? WHERE id = ?",
        title,
        description,
        workDetail,
        id);
  }
}
