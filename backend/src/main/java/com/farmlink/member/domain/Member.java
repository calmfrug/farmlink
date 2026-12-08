package com.farmlink.member.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** member 행. gradeName은 조회할 때 grade_policy를 조인해 채운다. */
public class Member {

  private Long id;
  private String email;
  private String password;
  private String name;
  private String phone;
  private String regionCode;
  private MemberType memberType;
  private MemberStatus status;
  private String gradeCode;
  private String gradeName;
  private LocalDate gradeLockedUntil;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  /** MyBatis 조회용. */
  public Member() {}

  /** 본인 가입: 일반회원, ACTIVE, 새싹 등급. password는 해시한 값이다. */
  public static Member newUser(
      String email,
      String passwordHash,
      String name,
      String phone,
      String regionCode,
      LocalDateTime now) {
    Member member = new Member();
    member.email = email;
    member.password = passwordHash;
    member.name = name;
    member.phone = phone;
    member.regionCode = regionCode;
    member.memberType = MemberType.USER;
    member.status = MemberStatus.ACTIVE;
    member.gradeCode = "SPROUT";
    member.createdAt = now;
    member.updatedAt = now;
    return member;
  }

  public Long getId() {
    return id;
  }

  public String getEmail() {
    return email;
  }

  public String getPassword() {
    return password;
  }

  public String getName() {
    return name;
  }

  public String getPhone() {
    return phone;
  }

  public String getRegionCode() {
    return regionCode;
  }

  public MemberType getMemberType() {
    return memberType;
  }

  public MemberStatus getStatus() {
    return status;
  }

  public String getGradeCode() {
    return gradeCode;
  }

  public String getGradeName() {
    return gradeName;
  }

  public LocalDate getGradeLockedUntil() {
    return gradeLockedUntil;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public LocalDateTime getUpdatedAt() {
    return updatedAt;
  }
}
