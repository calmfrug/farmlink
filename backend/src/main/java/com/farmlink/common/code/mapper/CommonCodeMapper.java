package com.farmlink.common.code.mapper;

import com.farmlink.common.code.dto.CodeItem;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CommonCodeMapper {

  boolean existsGroup(@Param("groupCode") String groupCode);

  List<CodeItem> findActive(@Param("groupCode") String groupCode);

  boolean existsActive(@Param("groupCode") String groupCode, @Param("code") String code);

  String findNameIncludingInactive(
      @Param("groupCode") String groupCode, @Param("code") String code);

  List<CodeItem> findAll(@Param("groupCode") String groupCode);

  CodeItem findOne(@Param("groupCode") String groupCode, @Param("code") String code);

  CodeItem findOneForUpdate(@Param("groupCode") String groupCode, @Param("code") String code);

  void insert(
      @Param("groupCode") String groupCode,
      @Param("code") String code,
      @Param("codeName") String codeName,
      @Param("sortOrder") int sortOrder);

  void update(
      @Param("groupCode") String groupCode,
      @Param("code") String code,
      @Param("codeName") String codeName,
      @Param("sortOrder") int sortOrder,
      @Param("useYn") String useYn);
}
