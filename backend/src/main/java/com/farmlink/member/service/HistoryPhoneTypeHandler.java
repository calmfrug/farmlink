package com.farmlink.member.service;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.TypeHandler;
import org.springframework.stereotype.Component;

@Component
public class HistoryPhoneTypeHandler implements TypeHandler<String> {

  private final HistoryPhoneCipher historyPhoneCipher;

  public HistoryPhoneTypeHandler(HistoryPhoneCipher historyPhoneCipher) {
    this.historyPhoneCipher = historyPhoneCipher;
  }

  @Override
  public void setParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
      throws SQLException {
    if (parameter == null) {
      ps.setNull(i, jdbcType == null ? Types.VARCHAR : jdbcType.TYPE_CODE);
      return;
    }
    ps.setString(i, historyPhoneCipher.encrypt(parameter));
  }

  @Override
  public String getResult(ResultSet rs, String columnName) throws SQLException {
    return decrypt(rs.getString(columnName));
  }

  @Override
  public String getResult(ResultSet rs, int columnIndex) throws SQLException {
    return decrypt(rs.getString(columnIndex));
  }

  @Override
  public String getResult(CallableStatement cs, int columnIndex) throws SQLException {
    return decrypt(cs.getString(columnIndex));
  }

  private String decrypt(String changes) {
    return changes == null ? null : historyPhoneCipher.decrypt(changes);
  }
}
