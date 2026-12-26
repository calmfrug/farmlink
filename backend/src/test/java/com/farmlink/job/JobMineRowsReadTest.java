package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobMineRowsReadTest extends IntegrationTestBase {

  private static final int OTHERS = 300;
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private long posterId;
  private long jobId;
  private long workerId;

  @BeforeEach
  void setUp() {
    posterId = MemberFixture.insertCounterpart(jdbc, "rows-poster@farm.com");
    workerId = MemberFixture.insertCounterpart(jdbc, "rows-worker@farm.com");
    jobId = job(posterId);
    long otherJobId = job(posterId);
    for (int i = 0; i < OTHERS; i++) {
      long memberId = MemberFixture.insertCounterpart(jdbc, "rows-" + i + "@farm.com");
      ApplicationFixture.insert(jdbc, jobId, memberId, "REJECTED");
      long other = ApplicationFixture.insert(jdbc, otherJobId, memberId, "APPLIED");
      WorkScheduleFixture.pending(jdbc, other, memberId, WORK_DATE);
    }
    long applied = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    WorkScheduleFixture.pending(jdbc, applied, workerId, WORK_DATE);
  }

  @Test
  @DisplayName("[JOB-01] 내 공고의 날짜별 자리와 답할 지원 조회는 다른 공고의 지원과 끝난 지원을 읽지 않는다")
  void readsOnlyPendingOfListedJobs() throws SQLException {
    Map<String, Object> params = Map.of("jobPostIds", List.of(jobId));

    assertThat(rowsRead("job.mapper.JobMapper.findDateSlotsByJobs", params, 2))
        .isLessThanOrEqualTo(12);
    assertThat(rowsRead("application.mapper.ApplicationMapper.countPendingByJob", params, 1))
        .isLessThanOrEqualTo(24);
    assertThat(rowsRead("application.mapper.ApplicationMapper.countPendingByDate", params, 2))
        .isLessThanOrEqualTo(40);
  }

  @Test
  @DisplayName("[APP-04] 오늘 근무 조회는 다른 작업자의 같은 날 근무를 읽지 않는다")
  void readsOnlyScheduleOfWorker() throws SQLException {
    Map<String, Object> params = Map.of("workerId", workerId, "workDate", WORK_DATE);

    assertThat(rowsRead("application.mapper.ApplicationMapper.findScheduleOfWorkerOn", params, 1))
        .isLessThanOrEqualTo(10);
  }

  @Test
  @DisplayName("[SEK-02] 가장 먼저 시작하는 공고 조회는 다른 회원의 공고와 뒤에 시작하는 공고의 날짜를 읽지 않는다")
  void readsOnlyDatesOfEarliestJob() throws SQLException {
    long otherPosterId = MemberFixture.insertCounterpart(jdbc, "rows-other-poster@farm.com");
    for (int i = 0; i < OTHERS; i++) {
      job(otherPosterId);
    }
    for (int i = 0; i < 20; i++) {
      JobFixture.insert(
          jdbc,
          posterId,
          "OPEN",
          CREATED_AT,
          List.of(WORK_DATE.plusDays(5), WORK_DATE.plusDays(6)));
    }
    Map<String, Object> params = Map.of("posterId", posterId, "today", WORK_DATE.minusDays(1));

    assertThat(rowsRead("job.mapper.JobMapper.findEarliestOpenDates", params, 2))
        .isLessThanOrEqualTo(120);
  }

  private long job(long posterId) {
    return JobFixture.insert(
        jdbc, posterId, "OPEN", CREATED_AT, List.of(WORK_DATE, WORK_DATE.plusDays(1)));
  }

  private long rowsRead(String statement, Map<String, Object> params, int expectedRows)
      throws SQLException {
    MapperQuery query = MapperQuery.of(sqlSessionFactory, "com.farmlink." + statement, params);
    Connection connection = DataSourceUtils.getConnection(jdbc.getDataSource());

    assertThat(query.rows(connection)).as(statement).hasSize(expectedRows);
    return query.rowsRead(connection);
  }
}
