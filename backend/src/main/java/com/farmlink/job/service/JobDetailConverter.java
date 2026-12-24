package com.farmlink.job.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.privacy.PersonalDataMasker;
import com.farmlink.common.rating.RatingAverage;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobSummaryRow;
import com.farmlink.job.dto.DateSlot;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.dto.JobFileItem;
import com.farmlink.job.dto.JobPosterSummary;
import com.farmlink.job.dto.JobSummary;
import com.farmlink.job.dto.MyApplicationRef;
import com.farmlink.job.dto.Viewer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class JobDetailConverter {

  private final ApplicationActivityChecker activityChecker;
  private final OfferActivityChecker offerChecker;
  private final JobWeatherProvider weatherProvider;

  public JobDetailConverter(
      ObjectProvider<ApplicationActivityChecker> activityChecker,
      ObjectProvider<OfferActivityChecker> offerChecker,
      ObjectProvider<JobWeatherProvider> weatherProvider) {
    this.activityChecker = activityChecker.getIfAvailable(NoApplicationActivityChecker::new);
    this.offerChecker = offerChecker.getIfAvailable(NoOfferActivityChecker::new);
    this.weatherProvider = weatherProvider.getIfAvailable(NoJobWeatherProvider::new);
  }

  JobDetail toPosterView(JobDetailRow row, List<DateSlot> dateSlots) {
    return toDetail(row, dateSlots, List.of(), new Viewer(row.posterId(), false), null);
  }

  JobDetail toDetail(
      JobDetailRow row,
      List<DateSlot> dateSlots,
      List<JobFileItem> files,
      Viewer viewer,
      Long myApplicantId) {
    boolean anonymous = viewer.isAnonymous();
    boolean ownerOrAdmin = viewer.admin() || viewer.isMember(row.posterId());
    String posterName = visibleName(row.posterName(), anonymous);
    MyApplicationRef myApplication =
        myApplicantId == null
            ? null
            : activityChecker.findLatestOf(row.id(), myApplicantId).orElse(null);
    Double posterAvgRating = RatingAverage.of(row.posterRatingSum(), row.posterReviewCount());
    return new JobDetail(
        row.id(),
        row.title(),
        row.regionCode(),
        row.regionName(),
        row.cropCode(),
        row.cropName(),
        row.workTypeCode(),
        row.workTypeName(),
        row.workDetail(),
        row.firstWorkDate(),
        row.lastWorkDate(),
        dateSlots.size(),
        row.dailyWage(),
        row.headcount(),
        row.remainingHeadcount(),
        row.status(),
        row.posterId(),
        posterName,
        row.posterGradeCode(),
        posterAvgRating,
        files.isEmpty() ? null : files.get(0).id(),
        row.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime(),
        null,
        null,
        anonymous ? PersonalDataMasker.maskAddress(row.regionName(), row.address()) : row.address(),
        anonymous ? null : row.latitude(),
        anonymous ? null : row.longitude(),
        row.startTime(),
        row.description(),
        dateSlots.stream().map(DateSlot::workDate).toList(),
        dateSlots,
        files,
        new JobPosterSummary(
            row.posterId(),
            posterName,
            row.posterGradeCode(),
            posterAvgRating,
            row.posterCompletedCount()),
        ownerOrAdmin ? row.hiddenReason() : null,
        ownerOrAdmin ? row.cancelReason() : null,
        myApplication,
        ownerOrAdmin
            ? activityChecker.hasActiveApplication(row.id())
                || offerChecker.hasOfferedOffer(row.id())
            : null,
        toOffset(row.blindedAt()),
        weatherProvider.daysOf(row.id()));
  }

  JobSummary toSearchSummary(JobSummaryRow row, boolean anonymous) {
    return toSummary(row, visibleName(row.posterName(), anonymous), null, null, null);
  }

  JobSummary toAdminSummary(JobSummaryRow row) {
    return toSummary(row, row.posterName(), null, null, row.hiddenReason());
  }

  JobSummary toMineSummary(JobSummaryRow row, Set<Long> jobIdsWithApplication) {
    boolean editable = row.status().isEditable();
    return toSummary(
        row,
        row.posterName(),
        editable,
        editable && !jobIdsWithApplication.contains(row.id()),
        row.hiddenReason());
  }

  private static String visibleName(String name, boolean anonymous) {
    return anonymous ? PersonalDataMasker.maskName(name) : name;
  }

  private static double kilometers(double meters) {
    return BigDecimal.valueOf(meters)
        .movePointLeft(3)
        .setScale(1, RoundingMode.HALF_UP)
        .doubleValue();
  }

  private JobSummary toSummary(
      JobSummaryRow row,
      String posterName,
      Boolean editable,
      Boolean deletable,
      String hiddenReason) {
    return new JobSummary(
        row.id(),
        row.title(),
        row.regionCode(),
        row.regionName(),
        row.cropCode(),
        row.cropName(),
        row.workTypeCode(),
        row.workTypeName(),
        row.workDetail(),
        row.firstWorkDate(),
        row.lastWorkDate(),
        row.workDayCount(),
        row.dailyWage(),
        row.headcount(),
        row.remainingHeadcount(),
        row.status(),
        row.posterId(),
        posterName,
        row.posterGradeCode(),
        RatingAverage.of(row.posterRatingSum(), row.posterReviewCount()),
        row.thumbnailFileId(),
        row.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime(),
        row.distanceM() == null ? null : kilometers(row.distanceM()),
        editable,
        deletable,
        hiddenReason,
        toOffset(row.blindedAt()));
  }

  private static OffsetDateTime toOffset(LocalDateTime time) {
    return time == null ? null : time.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
