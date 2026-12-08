package com.farmlink.member.mapper;

import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MemberMapper {

  boolean existsByEmail(@Param("email") String email);

  boolean existsByMemberType(@Param("memberType") MemberType memberType);

  void insert(Member member);

  Member findById(@Param("id") Long id);

  Member findByEmail(@Param("email") String email);

  MemberStatus findStatusById(@Param("id") Long id);
}
