package com.farmlink.job.domain;

import com.farmlink.common.limits.LocationLimits;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public class JobPost {

  private Long id;
  private Long posterId;
  private String title;
  private String regionCode;
  private String cropCode;
  private String workTypeCode;
  private String address;
  private BigDecimal latitude;
  private BigDecimal longitude;
  private LocalTime startTime;
  private LocalTime endTime;
  private int restMinutes;
  private int headcount;
  private int dailyWage;
  private Integer hourlyWage;
  private String description;
  private String workDetail;
  private LocalDate firstWorkDate;
  private LocalDate lastWorkDate;
  private JobStatus status;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
  private LocalDateTime blindedAt;
  private LocalDateTime blindClearedAt;
  private String requestKey;

  public JobPost() {}

  public static JobPost create(
      Long posterId,
      String title,
      String regionCode,
      String cropCode,
      String workTypeCode,
      String address,
      BigDecimal latitude,
      BigDecimal longitude,
      LocalTime startTime,
      LocalTime endTime,
      int restMinutes,
      int headcount,
      int dailyWage,
      Integer hourlyWage,
      String description,
      String workDetail,
      LocalDate firstWorkDate,
      LocalDate lastWorkDate,
      String requestKey,
      LocalDateTime now) {
    JobPost post = new JobPost();
    post.posterId = posterId;
    post.title = title;
    post.regionCode = regionCode;
    post.cropCode = cropCode;
    post.workTypeCode = workTypeCode;
    post.address = address;
    post.latitude = scaled(latitude);
    post.longitude = scaled(longitude);
    post.startTime = startTime;
    post.endTime = endTime;
    post.restMinutes = restMinutes;
    post.headcount = headcount;
    post.dailyWage = dailyWage;
    post.hourlyWage = hourlyWage;
    post.description = description;
    post.workDetail = workDetail;
    post.firstWorkDate = firstWorkDate;
    post.lastWorkDate = lastWorkDate;
    post.requestKey = requestKey;
    post.status = JobStatus.OPEN;
    post.createdAt = now;
    post.updatedAt = now;
    return post;
  }

  public void applyEdit(
      String title,
      String regionCode,
      String cropCode,
      String workTypeCode,
      String address,
      BigDecimal latitude,
      BigDecimal longitude,
      LocalTime startTime,
      LocalTime endTime,
      int restMinutes,
      int headcount,
      int dailyWage,
      Integer hourlyWage,
      String description,
      String workDetail,
      LocalDate firstWorkDate,
      LocalDate lastWorkDate,
      LocalDateTime now) {
    this.title = title;
    this.regionCode = regionCode;
    this.cropCode = cropCode;
    this.workTypeCode = workTypeCode;
    this.address = address;
    this.latitude = scaled(latitude);
    this.longitude = scaled(longitude);
    this.startTime = startTime;
    this.endTime = endTime;
    this.restMinutes = restMinutes;
    this.headcount = headcount;
    this.dailyWage = dailyWage;
    this.hourlyWage = hourlyWage;
    this.description = description;
    this.workDetail = workDetail;
    this.firstWorkDate = firstWorkDate;
    this.lastWorkDate = lastWorkDate;
    this.updatedAt = now;
  }

  private static BigDecimal scaled(BigDecimal value) {
    return value == null ? null : value.setScale(LocationLimits.SCALE, RoundingMode.HALF_UP);
  }

  public Long getId() {
    return id;
  }

  public Long getPosterId() {
    return posterId;
  }

  public String getTitle() {
    return title;
  }

  public int getDailyWage() {
    return dailyWage;
  }

  public Integer getHourlyWage() {
    return hourlyWage;
  }

  public LocalDate getLastWorkDate() {
    return lastWorkDate;
  }

  public LocalDateTime getBlindedAt() {
    return blindedAt;
  }

  public LocalDateTime getBlindClearedAt() {
    return blindClearedAt;
  }

  public JobStatus getStatus() {
    return status;
  }

  public LocalDate getFirstWorkDate() {
    return firstWorkDate;
  }

  public String getRegionCode() {
    return regionCode;
  }

  public String getCropCode() {
    return cropCode;
  }

  public String getWorkTypeCode() {
    return workTypeCode;
  }

  public String getAddress() {
    return address;
  }

  public BigDecimal getLatitude() {
    return latitude;
  }

  public BigDecimal getLongitude() {
    return longitude;
  }

  public LocalTime getStartTime() {
    return startTime;
  }

  public LocalTime getEndTime() {
    return endTime;
  }

  public int getRestMinutes() {
    return restMinutes;
  }

  public int getHeadcount() {
    return headcount;
  }

  public String getDescription() {
    return description;
  }

  public String getRequestKey() {
    return requestKey;
  }

  public String getWorkDetail() {
    return workDetail;
  }
}
