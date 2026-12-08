package com.farmlink.member.mapper;

import com.farmlink.member.domain.Member;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MemberMapper {

  boolean existsByEmail(@Param("email") String email);

  /** 생성한 id를 member에 채운다. */
  void insert(Member member);

  Member findById(@Param("id") Long id);
}
