package com.farmlink.seeker.domain;

import com.farmlink.job.domain.WageType;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class SeekerPost {

  private Long id;
  private Long memberId;
  private String title;
  private String regionCode;
  private String workTypeCode;
  private int desiredWage;
  private WageType desiredWageType;
  private String intro;
  private LocalDate firstAvailableDate;
  private LocalDate lastAvailableDate;
  private SeekerPostStatus status;
  private LocalDateTime blindedAt;
  private LocalDateTime blindClearedAt;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public SeekerPost() {}

  public static SeekerPost create(
      Long memberId,
      String title,
      String regionCode,
      String workTypeCode,
      int desiredWage,
      WageType desiredWageType,
      String intro,
      LocalDate firstAvailableDate,
      LocalDate lastAvailableDate,
      LocalDateTime now) {
    SeekerPost post = new SeekerPost();
    post.memberId = memberId;
    post.title = title;
    post.regionCode = regionCode;
    post.workTypeCode = workTypeCode;
    post.desiredWage = desiredWage;
    post.desiredWageType = desiredWageType;
    post.intro = intro;
    post.firstAvailableDate = firstAvailableDate;
    post.lastAvailableDate = lastAvailableDate;
    post.status = SeekerPostStatus.OPEN;
    post.createdAt = now;
    post.updatedAt = now;
    return post;
  }

  public void applyEdit(
      String title,
      String regionCode,
      String workTypeCode,
      int desiredWage,
      WageType desiredWageType,
      String intro,
      LocalDate firstAvailableDate,
      LocalDate lastAvailableDate,
      LocalDateTime now) {
    this.title = title;
    this.regionCode = regionCode;
    this.workTypeCode = workTypeCode;
    this.desiredWage = desiredWage;
    this.desiredWageType = desiredWageType;
    this.intro = intro;
    this.firstAvailableDate = firstAvailableDate;
    this.lastAvailableDate = lastAvailableDate;
    this.updatedAt = now;
  }

  public boolean isInProgress(LocalDate today) {
    return status == SeekerPostStatus.OPEN && !lastAvailableDate.isBefore(today);
  }

  public Long getId() {
    return id;
  }

  public Long getMemberId() {
    return memberId;
  }

  public String getTitle() {
    return title;
  }

  public String getRegionCode() {
    return regionCode;
  }

  public String getWorkTypeCode() {
    return workTypeCode;
  }

  public int getDesiredWage() {
    return desiredWage;
  }

  public WageType getDesiredWageType() {
    return desiredWageType;
  }

  public String getIntro() {
    return intro;
  }

  public LocalDate getFirstAvailableDate() {
    return firstAvailableDate;
  }

  public LocalDate getLastAvailableDate() {
    return lastAvailableDate;
  }

  public SeekerPostStatus getStatus() {
    return status;
  }

  public LocalDateTime getBlindedAt() {
    return blindedAt;
  }

  public LocalDateTime getBlindClearedAt() {
    return blindClearedAt;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public LocalDateTime getUpdatedAt() {
    return updatedAt;
  }
}
