package com.farmlink.admin.mapper;

import com.farmlink.admin.domain.AccessAction;
import com.farmlink.admin.domain.AdminAccessLogRow;
import com.farmlink.admin.dto.AccessLogSearchRequest;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AdminAccessLogMapper {

  void insert(
      @Param("adminId") Long adminId,
      @Param("action") AccessAction action,
      @Param("targetMemberId") Long targetMemberId,
      @Param("summary") String summary,
      @Param("createdAt") LocalDateTime createdAt);

  List<AdminAccessLogRow> findRows(
      @Param("condition") AccessLogSearchRequest condition,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countRows(@Param("condition") AccessLogSearchRequest condition);
}
