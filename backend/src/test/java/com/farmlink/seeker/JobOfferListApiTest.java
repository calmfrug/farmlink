package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.seeker.domain.OfferStatus;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;

class JobOfferListApiTest extends JobOfferApiBase {

  @Autowired SqlSessionTemplate sqlSession;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private static final LocalDateTime T1 = LocalDateTime.of(2031, 3, 5, 9, 0);
  private static final LocalDateTime T2 = LocalDateTime.of(2031, 3, 6, 9, 0);
  private static final LocalDateTime T3 = LocalDateTime.of(2031, 3, 7, 9, 0);

  @Test
  @DisplayName(
      "[SEK-03] 구인자가 공고별 목록을 조회하면 그 공고의 제안만 최신순으로 오고 worker가 채워지고 poster는 null이며 status로 거른다")
  void listByJobReturnsOwnJobOffersNewestFirst() throws Exception {
    long otherPost = inProgressPost(otherId);
    long declined = offer(jobId, postId, workerId, "DECLINED", T1);
    long canceled = offer(jobId, otherPost, otherId, "CANCELED", T2);
    long offered = offer(jobId, postId, workerId, "OFFERED", T3);
    offer(openJob(posterId), postId, workerId, "OFFERED", T3);

    mockMvc
        .perform(get("/api/jobs/{id}/offers", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(contains((int) offered, (int) canceled, (int) declined)))
        .andExpect(jsonPath("$.content[0].worker.id").value(workerId))
        .andExpect(jsonPath("$.content[0].worker.name").isNotEmpty())
        .andExpect(jsonPath("$.content[0].poster").value(nullValue()))
        .andExpect(jsonPath("$.content[0].job.id").value(jobId))
        .andExpect(jsonPath("$.content[0].job.workDates[0]").value("2031-03-15"));
    mockMvc
        .perform(get("/api/jobs/{id}/offers", jobId).param("status", "CANCELED").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) canceled)));
  }

  @Test
  @DisplayName("[SEK-03] 구직자가 받은 목록을 조회하면 자기 제안만 최신순으로 오고 poster가 채워지고 worker는 null이며 status로 거른다")
  void listReceivedReturnsOwnOffersNewestFirst() throws Exception {
    long otherJob = JobFixture.insert(jdbc, posterId, "OPEN");
    long olderOffer = offer(jobId, postId, workerId, "DECLINED", T1);
    long newerOffer = offer(otherJob, postId, workerId, "OFFERED", T3);
    offer(jobId, inProgressPost(otherId), otherId, "OFFERED", T2);

    mockMvc
        .perform(get("/api/offers/received").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) newerOffer, (int) olderOffer)))
        .andExpect(jsonPath("$.content[0].poster.id").value(posterId))
        .andExpect(jsonPath("$.content[0].poster.name").isNotEmpty())
        .andExpect(jsonPath("$.content[0].worker").value(nullValue()))
        .andExpect(jsonPath("$.content[0].job.id").value(otherJob));
    mockMvc
        .perform(get("/api/offers/received").param("status", "DECLINED").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) olderOffer)));
  }

  @Test
  @DisplayName("[SEK-03] 시급 공고의 받은 제안은 공고 요약에 시급, 시작·끝 시간, 쉬는 시간이 있다")
  void jobSummaryHasPayAndTime() throws Exception {
    JobFixture.setHourlyPay(jdbc, jobId, 11500, "13:30", 30, 57500);
    offer(jobId, postId, workerId, "OFFERED", T1);

    mockMvc
        .perform(get("/api/offers/received").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].job.dailyWage").value(57500))
        .andExpect(jsonPath("$.content[0].job.hourlyWage").value(11500))
        .andExpect(jsonPath("$.content[0].job.startTime").value("08:00"))
        .andExpect(jsonPath("$.content[0].job.endTime").value("13:30"))
        .andExpect(jsonPath("$.content[0].job.restMinutes").value(30))
        .andExpect(jsonPath("$.content[0].job.remainingHeadcount").value(3));
  }

  @Test
  @DisplayName("[SEK-03] 첫 쪽이 가득 차면 공고별 제안 건수는 공고와 status 조건을 함께 적용한 수다")
  void listByJobCountAppliesJobAndStatus() throws Exception {
    long anotherJob = openJob(posterId);
    long otherPost = inProgressPost(otherId);
    offer(jobId, postId, workerId, "OFFERED", T1);
    offer(jobId, otherPost, otherId, "OFFERED", T2);
    offer(jobId, postId, workerId, "CANCELED", T3);
    offer(anotherJob, otherPost, otherId, "OFFERED", T3);

    mockMvc
        .perform(
            get("/api/jobs/{id}/offers", jobId)
                .param("status", "OFFERED")
                .param("size", "1")
                .session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[SEK-03] 첫 쪽이 가득 차면 받은 제안 건수는 작업자와 status 조건을 함께 적용한 수다")
  void listReceivedCountAppliesWorkerAndStatus() throws Exception {
    long job2 = openJob(posterId);
    long job3 = openJob(posterId);
    long job4 = openJob(posterId);
    long otherPost = inProgressPost(otherId);
    offer(jobId, postId, workerId, "OFFERED", T1);
    offer(job2, postId, workerId, "OFFERED", T2);
    offer(job3, postId, workerId, "CANCELED", T3);
    offer(job4, otherPost, otherId, "OFFERED", T3);

    mockMvc
        .perform(
            get("/api/offers/received")
                .param("status", "OFFERED")
                .param("size", "1")
                .session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[SEK-03] 조회할 수 있는 다른 회원의 공고별 목록은 403 FORBIDDEN이다")
  void listByJobOfViewableOthersJobIsForbidden() throws Exception {
    mockMvc
        .perform(get("/api/jobs/{id}/offers", jobId).session(other))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[SEK-03] 조회할 수 없는 다른 회원의 공고나 없는 공고의 목록은 404 NOT_FOUND다")
  void listByJobOfHiddenOrMissingJobIsNotFound() throws Exception {
    long pending = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}/offers", pending).session(other))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(get("/api/jobs/{id}/offers", 987654321L).session(poster))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-03] 공고별 목록과 받은 목록은 제안 수와 상관없이 같은 수의 SELECT로 읽고 작업일을 모두 담는다")
  void listsReadWithConstantSelectCount() throws Exception {
    offer(jobId, postId, workerId, "OFFERED", T1);
    mockMvc.perform(get("/api/jobs/{id}/offers", jobId).session(poster)).andExpect(status().isOk());
    mockMvc.perform(get("/api/offers/received").session(worker)).andExpect(status().isOk());
    sqlSession.clearCache();
    long beforeOne = selectCount();
    mockMvc.perform(get("/api/jobs/{id}/offers", jobId).session(poster)).andExpect(status().isOk());
    mockMvc.perform(get("/api/offers/received").session(worker)).andExpect(status().isOk());
    long perOneOffer = selectCount() - beforeOne;

    for (int i = 0; i < 3; i++) {
      long job =
          JobFixture.insert(
              jdbc, posterId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5), TODAY.plusDays(6)));
      offer(job, postId, workerId, "OFFERED", T2.plusMinutes(i));
      long extraWorker =
          MemberFixture.insert(jdbc, passwordEncoder, "extra" + i + "@farm.com", "USER", "ACTIVE");
      long closedPost =
          SeekerPostFixture.insert(
              jdbc, extraWorker, "CLOSED", CREATED_AT, List.of(TODAY.plusDays(2)));
      offer(jobId, closedPost, extraWorker, "OFFERED", T3.plusMinutes(i));
    }
    sqlSession.clearCache();
    long before = selectCount();
    mockMvc
        .perform(get("/api/jobs/{id}/offers", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(4)));
    mockMvc
        .perform(get("/api/offers/received").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(4)))
        .andExpect(jsonPath("$.content[0].job.workDates", hasSize(2)));
    long perManyOffers = selectCount() - before;

    assertThat(perManyOffers).isEqualTo(perOneOffer);
  }

  @Test
  @DisplayName("[SEK-03] 받은 제안이 많아도 회원 통계는 한 쪽의 제안에만 붙여 읽는 행이 늘지 않는다")
  void listReceivedReadsStatsOfOnePageOnly() throws Exception {
    long last = 0;
    for (int i = 0; i < 60; i++) {
      last = offer(openJob(posterId), postId, workerId, "CANCELED", T1.plusMinutes(i));
    }
    Map<String, Object> params = new HashMap<>();
    params.put("workerId", workerId);
    params.put("status", null);
    params.put("today", TODAY);
    params.put("limit", 2);
    params.put("offset", 0L);
    MapperQuery query =
        MapperQuery.of(
            sqlSessionFactory,
            "com.farmlink.seeker.mapper.JobOfferMapper.findReceivedRows",
            params);
    Connection connection = DataSourceUtils.getConnection(jdbc.getDataSource());

    List<Map<String, Object>> rows = query.rows(connection);
    long read = query.rowsRead(connection);

    assertThat(rows).hasSize(2);
    assertThat(rows.getFirst()).containsEntry("id", last);
    assertThat(read).isLessThanOrEqualTo(400);
  }

  @ParameterizedTest
  @NullSource
  @EnumSource(
      value = OfferStatus.class,
      names = {"CANCELED"})
  @DisplayName("[SEK-03] 한 공고의 보낸 제안이 늘어도 한 쪽을 읽는 행 수는 그대로다")
  void listByJobReadsRowsOfOnePageOnly(OfferStatus status) throws Exception {
    for (int i = 0; i < 30; i++) {
      offer(jobId, postId, workerId, "CANCELED", T1.plusMinutes(i));
    }
    long readOf30 = byJobQuery(status).rowsRead(connection());
    long last = 0;
    for (int i = 30; i < 300; i++) {
      last = offer(jobId, postId, workerId, "CANCELED", T1.plusMinutes(i));
    }

    List<Map<String, Object>> rows = byJobQuery(status).rows(connection());
    long readOf300 = byJobQuery(status).rowsRead(connection());

    assertThat(rows).extracting(row -> row.get("id")).containsExactly(last, last - 1);
    assertThat(readOf300).isLessThanOrEqualTo(readOf30 + 10).isLessThanOrEqualTo(100);
  }

  private MapperQuery byJobQuery(OfferStatus status) {
    Map<String, Object> params = new HashMap<>();
    params.put("jobPostId", jobId);
    params.put("status", status == null ? null : status.name());
    params.put("today", TODAY);
    params.put("limit", 2);
    params.put("offset", 0L);
    return MapperQuery.of(
        sqlSessionFactory, "com.farmlink.seeker.mapper.JobOfferMapper.findByJobRows", params);
  }

  private Connection connection() {
    return DataSourceUtils.getConnection(jdbc.getDataSource());
  }

  private long selectCount() {
    return jdbc.queryForObject(
        "SHOW SESSION STATUS LIKE 'Com_select'", (rs, row) -> rs.getLong("Value"));
  }

  private long offer(long job, long seekerPost, long workerOf, String status, LocalDateTime at) {
    return JobOfferFixture.insert(jdbc, job, seekerPost, posterId, workerOf, status, at, null);
  }
}
