package com.farmlink.settlement.mapper;

import com.farmlink.settlement.domain.SettlementRole;
import com.farmlink.settlement.domain.SettlementRow;
import com.farmlink.settlement.domain.SettlementSource;
import com.farmlink.settlement.domain.SettlementStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SettlementMapper {

  SettlementSource findSourceForShare(@Param("applicationId") Long applicationId);

  SettlementRow findByApplicationId(@Param("applicationId") Long applicationId);

  void insert(
      @Param("applicationId") Long applicationId,
      @Param("posterId") Long posterId,
      @Param("workerId") Long workerId,
      @Param("dailyWage") int dailyWage,
      @Param("workDays") int workDays,
      @Param("amount") int amount,
      @Param("createdAt") LocalDateTime createdAt);

  SettlementRow findById(@Param("id") Long id);

  SettlementRow findByIdForUpdate(@Param("id") Long id);

  void markPaid(@Param("id") Long id, @Param("paidAt") LocalDateTime paidAt);

  List<SettlementRow> findRows(
      @Param("memberId") Long memberId,
      @Param("role") SettlementRole role,
      @Param("status") SettlementStatus status,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long count(
      @Param("memberId") Long memberId,
      @Param("role") SettlementRole role,
      @Param("status") SettlementStatus status);

  List<SettlementRow> findRowsCreatedBetween(
      @Param("fromAt") LocalDateTime fromAt,
      @Param("toAt") LocalDateTime toAt,
      @Param("limit") int limit);

  long countCreatedBetween(
      @Param("fromAt") LocalDateTime fromAt, @Param("toAt") LocalDateTime toAt);

  boolean existsUnpaidOf(@Param("memberId") Long memberId);
}
