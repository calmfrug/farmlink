package com.farmlink.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.BlockFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SeekerPostFixture;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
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
class AdminListRowsReadTest extends IntegrationTestBase {

  private static final int ROWS = 300;
  private static final int PAGE = 2;
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private long memberId;

  @BeforeEach
  void setUp() {
    memberId = MemberFixture.insertCounterpart(jdbc, "rows-0@farm.com");
  }

  @Test
  @DisplayName("[JOB-04] 관리자 공고 목록은 조건이 없으면 가장 나중에 올린 쪽만 읽는다")
  void jobsReadOnlyFirstPage() throws SQLException {
    List<LocalDate> manyDates = TODAY.datesUntil(TODAY.plusDays(900)).toList();
    long last = JobFixture.insert(jdbc, memberId, "OPEN", CREATED_AT, manyDates);
    for (int i = 0; i < ROWS; i++) {
      last = JobFixture.insert(jdbc, memberId, "OPEN");
    }

    assertFirstPage(70, last, "job.mapper.JobMapper.findForAdmin", postParams());
  }

  @Test
  @DisplayName("[SEK-05] 관리자 구직 글 목록은 조건이 없으면 가장 나중에 올린 쪽만 읽는다")
  void seekerPostsReadOnlyFirstPage() throws SQLException {
    long last = 0;
    for (int i = 0; i < ROWS; i++) {
      last =
          SeekerPostFixture.insert(
              jdbc, memberId, "CLOSED", CREATED_AT, List.of(TODAY.plusDays(1)));
    }

    assertFirstPage(70, last, "seeker.mapper.SeekerPostMapper.findForAdmin", postParams());
  }

  @Test
  @DisplayName("[RPT-04] 관리자 신고 목록은 조건이 없으면 가장 나중에 받은 쪽만 읽는다")
  void reportsReadOnlyFirstPage() throws SQLException {
    long last = 0;
    for (int i = 1; i <= ROWS; i++) {
      last = ReportFixture.insert(jdbc, member(i), memberId, CREATED_AT);
    }
    Map<String, Object> params = new HashMap<>();
    params.put("condition", nulls("status", "reasonType"));
    params.put("fromAt", null);
    params.put("toAt", null);

    assertFirstPage(20, last, "report.mapper.ReportMapper.search", params);
  }

  @Test
  @DisplayName("[RPT-07] 관리자 차단 목록은 조건이 없으면 가장 나중에 생긴 쪽만 읽는다")
  void blocksReadOnlyFirstPage() throws SQLException {
    long last = 0;
    for (int i = 1; i <= ROWS; i++) {
      last = BlockFixture.active(jdbc, memberId, member(i), memberId, CREATED_AT);
    }
    Map<String, Object> params = new HashMap<>();
    params.put("condition", nulls("memberId", "active"));

    assertFirstPage(30, last, "report.mapper.BlockMapper.search", params);
  }

  private long member(int i) {
    return MemberFixture.insertCounterpart(jdbc, "rows-" + i + "@farm.com");
  }

  private static Map<String, Object> postParams() {
    Map<String, Object> params = nulls("status", "keyword");
    params.put("blinded", false);
    params.put("today", TODAY);
    return params;
  }

  private static Map<String, Object> nulls(String... names) {
    Map<String, Object> params = new HashMap<>();
    for (String name : names) {
      params.put(name, null);
    }
    return params;
  }

  private void assertFirstPage(
      long maxRows, long newestId, String statement, Map<String, Object> params)
      throws SQLException {
    params.put("limit", PAGE);
    params.put("offset", 0L);
    MapperQuery query = MapperQuery.of(sqlSessionFactory, "com.farmlink." + statement, params);
    Connection connection = DataSourceUtils.getConnection(jdbc.getDataSource());

    List<Map<String, Object>> rows = query.rows(connection);
    long read = query.rowsRead(connection);

    assertThat(rows).hasSize(PAGE);
    assertThat(rows.getFirst()).containsEntry("id", newestId);
    assertThat(read).as(statement).isLessThanOrEqualTo(maxRows);
  }
}
