package com.farmlink.report.mapper;

import com.farmlink.report.domain.MemberBlock;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface BlockMapper {

  void insert(MemberBlock block);

  Long findActiveIdForShare(@Param("lowId") Long lowId, @Param("highId") Long highId);

  boolean existsActiveForShare(@Param("lowId") Long lowId, @Param("highId") Long highId);
}
