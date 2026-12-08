package com.farmlink.member.mapper;

import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MemberMapper {

  boolean existsByEmail(@Param("email") String email);

  /** 생성한 id를 member에 채운다. */
  void insert(Member member);

  Member findById(@Param("id") Long id);

  /** 로그인용. password를 포함한다. 잠금 없이 읽는다. */
  Member findByEmail(@Param("email") String email);

  /** 회원이 없으면 null. 잠금 없는 PK 읽기다. */
  MemberStatus findStatusById(@Param("id") Long id);
}
