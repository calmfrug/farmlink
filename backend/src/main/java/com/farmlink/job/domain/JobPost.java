package com.farmlink.job.domain;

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
  private LocalTime startTime;
  private LocalTime endTime;
  private int headcount;
  private int dailyWage;
  private String description;
  private LocalDate firstWorkDate;
  private LocalDate lastWorkDate;
  private JobStatus status;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public JobPost() {}

  public static JobPost create(
      Long posterId,
      String title,
      String regionCode,
      String cropCode,
      String workTypeCode,
      String address,
      LocalTime startTime,
      LocalTime endTime,
      int headcount,
      int dailyWage,
      String description,
      LocalDate firstWorkDate,
      LocalDate lastWorkDate,
      LocalDateTime now) {
    JobPost post = new JobPost();
    post.posterId = posterId;
    post.title = title;
    post.regionCode = regionCode;
    post.cropCode = cropCode;
    post.workTypeCode = workTypeCode;
    post.address = address;
    post.startTime = startTime;
    post.endTime = endTime;
    post.headcount = headcount;
    post.dailyWage = dailyWage;
    post.description = description;
    post.firstWorkDate = firstWorkDate;
    post.lastWorkDate = lastWorkDate;
    post.status = JobStatus.PENDING;
    post.createdAt = now;
    post.updatedAt = now;
    return post;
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

  public LocalDate getLastWorkDate() {
    return lastWorkDate;
  }

  public JobStatus getStatus() {
    return status;
  }

  public LocalDate getFirstWorkDate() {
    return firstWorkDate;
  }
}
