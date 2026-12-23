package com.farmlink.support;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;

public record MapperQuery(String sql, List<Object> args) {

  public static MapperQuery of(SqlSessionFactory factory, String statement, Object params) {
    Configuration configuration = factory.getConfiguration();
    BoundSql bound = configuration.getMappedStatement(statement).getBoundSql(params);
    List<Object> args = new ArrayList<>();
    for (ParameterMapping mapping : bound.getParameterMappings()) {
      String property = mapping.getProperty();
      args.add(
          bound.hasAdditionalParameter(property)
              ? bound.getAdditionalParameter(property)
              : configuration.newMetaObject(params).getValue(property));
    }
    return new MapperQuery(bound.getSql(), args);
  }

  public MapperQuery mapSql(UnaryOperator<String> change) {
    return new MapperQuery(change.apply(sql), args);
  }

  public List<Map<String, Object>> explain(Connection connection) {
    try {
      return mapSql(query -> "EXPLAIN " + query).rows(connection);
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  public List<Map<String, Object>> rows(Connection connection) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int i = 0; i < args.size(); i++) {
        statement.setObject(i + 1, args.get(i));
      }
      try (ResultSet rs = statement.executeQuery()) {
        List<Map<String, Object>> rows = new ArrayList<>();
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
            row.put(rs.getMetaData().getColumnLabel(i), rs.getObject(i));
          }
          rows.add(row);
        }
        return rows;
      }
    }
  }

  public long rowsRead(Connection connection) throws SQLException {
    long first = handlerReads(connection);
    long second = handlerReads(connection);
    rows(connection);
    return handlerReads(connection) - second - (second - first);
  }

  private static long handlerReads(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet rs = statement.executeQuery("SHOW SESSION STATUS LIKE 'Handler_read%'")) {
      long sum = 0;
      while (rs.next()) {
        sum += rs.getLong(2);
      }
      return sum;
    }
  }
}
