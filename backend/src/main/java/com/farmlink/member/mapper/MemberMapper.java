package com.farmlink.member.mapper;

import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MemberMapper {

  boolean existsByEmail(@Param("email") String email);

  boolean existsByMemberType(@Param("memberType") MemberType memberType);

  void insert(Member member);

  Member findById(@Param("id") Long id);

  Member findByIdForUpdate(@Param("id") Long id);

  void updateProfile(
      @Param("id") Long id,
      @Param("name") String name,
      @Param("phone") String phone,
      @Param("regionCode") String regionCode,
      @Param("updatedAt") LocalDateTime updatedAt);

  void updatePassword(
      @Param("id") Long id,
      @Param("password") String password,
      @Param("updatedAt") LocalDateTime updatedAt);

  Member findByEmail(@Param("email") String email);

  MemberStatus findStatusById(@Param("id") Long id);
}
