package com.farmlink.seeker.mapper;

import com.farmlink.member.domain.MemberLock;
import com.farmlink.seeker.domain.FavoriteWorker;
import com.farmlink.seeker.domain.FavoriteWorkerRow;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface FavoriteWorkerMapper {

  void insert(FavoriteWorker favoriteWorker);

  FavoriteWorkerRow findRowById(@Param("id") Long id, @Param("today") LocalDate today);

  List<FavoriteWorkerRow> findRows(
      @Param("posterId") Long posterId,
      @Param("today") LocalDate today,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countRows(@Param("posterId") Long posterId);

  boolean existsCompletedApplication(
      @Param("posterId") Long posterId, @Param("workerId") Long workerId);

  Long findId(@Param("posterId") Long posterId, @Param("workerId") Long workerId);

  int deleteById(@Param("id") Long id);

  List<Long> findIdsByMember(@Param("memberId") Long memberId);

  MemberLock findMember(@Param("id") Long id);

  boolean existsFavorite(@Param("posterId") Long posterId, @Param("workerId") Long workerId);

  boolean existsActiveBlock(@Param("posterId") Long posterId, @Param("workerId") Long workerId);
}
