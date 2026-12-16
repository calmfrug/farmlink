package com.farmlink.notification.mapper;

import com.farmlink.notification.domain.NotificationOutboxRow;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NotificationOutboxMapper {

  void insertAll(@Param("rows") List<NotificationOutboxRow> rows);
}
