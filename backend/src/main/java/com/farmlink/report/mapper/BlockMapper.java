package com.farmlink.report.mapper;

import com.farmlink.report.domain.BlockLock;
import com.farmlink.report.domain.BlockPair;
import com.farmlink.report.domain.BlockRow;
import com.farmlink.report.domain.MemberBlock;
import com.farmlink.report.dto.BlockSearchRequest;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface BlockMapper {

  void insert(MemberBlock block);

  Long findActiveIdForShare(@Param("lowId") Long lowId, @Param("highId") Long highId);

  boolean existsActiveForShare(@Param("lowId") Long lowId, @Param("highId") Long highId);

  List<BlockRow> search(
      @Param("condition") BlockSearchRequest condition,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countSearch(@Param("condition") BlockSearchRequest condition);

  BlockRow findRowById(@Param("id") Long id);

  BlockPair findPairById(@Param("id") Long id);

  BlockLock findByIdForUpdate(@Param("id") Long id);

  void release(
      @Param("id") Long id,
      @Param("releasedAt") LocalDateTime releasedAt,
      @Param("releasedBy") Long releasedBy,
      @Param("releaseReason") String releaseReason);
}
