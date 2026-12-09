package com.farmlink.settlement.mapper;

import com.farmlink.settlement.domain.SettlementRow;
import com.farmlink.settlement.domain.SettlementSource;
import java.time.LocalDateTime;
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
}
