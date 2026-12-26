package com.farmlink.job.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.privacy.PersonalDataMasker;
import com.farmlink.common.rating.RatingAverage;
import com.farmlink.job.domain.JobDateSlotRow;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobPay;
import com.farmlink.job.domain.JobSummaryRow;
import com.farmlink.job.dto.DateSlot;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.dto.JobFileItem;
import com.farmlink.job.dto.JobPosterSummary;
import com.farmlink.job.dto.JobSummary;
import com.farmlink.job.dto.MyApplicationRef;
import com.farmlink.job.dto.MyJobDateSlot;
import com.farmlink.job.dto.PendingApplications;
import com.farmlink.job.dto.Viewer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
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
    List<LocalDate> workDates = dateSlots.stream().map(DateSlot::workDate).toList();
    return new JobDetail(
        row.id(),
        visibleText(row.title(), row.posterName(), anonymous),
        row.regionCode(),
        row.regionName(),
        row.cropCode(),
        row.cropName(),
        row.workTypeCode(),
        row.workTypeName(),
        visibleText(row.workDetail(), row.posterName(), anonymous),
        row.firstWorkDate(),
        row.lastWorkDate(),
        dateSlots.size(),
        row.dailyWage(),
        row.hourlyWage(),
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
        row.endTime(),
        row.restMinutes(),
        JobPay.workMinutes(row.startTime(), row.endTime(), row.restMinutes()),
        visibleText(row.description(), row.posterName(), anonymous),
        workDates,
        viewer.isMember(row.posterId()) ? withPendingCounts(row.id(), dateSlots) : dateSlots,
        anonymous ? files.stream().map(JobFileItem::withoutOriginalName).toList() : files,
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
        weatherProvider.daysOf(row.latitude(), row.longitude(), row.startTime(), workDates));
  }

  JobSummary toSearchSummary(JobSummaryRow row, boolean anonymous) {
    return toSummary(row, anonymous, null, null, null, null, null, null);
  }

  JobSummary toAdminSummary(JobSummaryRow row) {
    return toSummary(row, false, null, null, row.hiddenReason(), null, null, null);
  }

  JobSummary toMineSummary(
      JobSummaryRow row,
      Set<Long> jobIdsWithApplication,
      List<JobDateSlotRow> dateSlots,
      PendingApplications pending) {
    boolean editable = row.status().isEditable();
    return toSummary(
        row,
        false,
        editable,
        editable && !jobIdsWithApplication.contains(row.id()),
        row.hiddenReason(),
        dateSlots.stream().map(slot -> toMyDateSlot(slot, pending)).toList(),
        pending.count(),
        pending.nextResponseDeadline());
  }

  private List<DateSlot> withPendingCounts(Long jobId, List<DateSlot> dateSlots) {
    Map<LocalDate, Integer> counts =
        activityChecker
            .pendingByJob(List.of(jobId))
            .getOrDefault(jobId, PendingApplications.NONE)
            .countByDate();
    return dateSlots.stream()
        .map(slot -> slot.withPendingCount(counts.getOrDefault(slot.workDate(), 0)))
        .toList();
  }

  private static MyJobDateSlot toMyDateSlot(JobDateSlotRow slot, PendingApplications pending) {
    return new MyJobDateSlot(
        slot.workDate(),
        slot.acceptedCount(),
        slot.remaining(),
        pending.countByDate().getOrDefault(slot.workDate(), 0));
  }

  private static String visibleName(String name, boolean anonymous) {
    return anonymous ? PersonalDataMasker.maskName(name) : name;
  }

  private static String visibleText(String text, String posterName, boolean anonymous) {
    return anonymous ? PersonalDataMasker.maskText(text, posterName) : text;
  }

  private static double kilometers(double meters) {
    return BigDecimal.valueOf(meters)
        .movePointLeft(3)
        .setScale(1, RoundingMode.HALF_UP)
        .doubleValue();
  }

  private JobSummary toSummary(
      JobSummaryRow row,
      boolean anonymous,
      Boolean editable,
      Boolean deletable,
      String hiddenReason,
      List<MyJobDateSlot> dateSlots,
      Integer pendingCount,
      LocalDate nextResponseDeadline) {
    return new JobSummary(
        row.id(),
        visibleText(row.title(), row.posterName(), anonymous),
        row.regionCode(),
        row.regionName(),
        row.cropCode(),
        row.cropName(),
        row.workTypeCode(),
        row.workTypeName(),
        visibleText(row.workDetail(), row.posterName(), anonymous),
        row.firstWorkDate(),
        row.lastWorkDate(),
        row.workDayCount(),
        row.dailyWage(),
        row.hourlyWage(),
        row.startTime(),
        row.endTime(),
        row.restMinutes(),
        JobPay.workMinutes(row.startTime(), row.endTime(), row.restMinutes()),
        row.headcount(),
        row.remainingHeadcount(),
        row.status(),
        row.posterId(),
        visibleName(row.posterName(), anonymous),
        row.posterGradeCode(),
        RatingAverage.of(row.posterRatingSum(), row.posterReviewCount()),
        row.thumbnailFileId(),
        row.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime(),
        row.distanceM() == null ? null : kilometers(row.distanceM()),
        row.remainingOnDate(),
        dateSlots,
        pendingCount,
        nextResponseDeadline,
        editable,
        deletable,
        hiddenReason,
        toOffset(row.blindedAt()));
  }

  private static OffsetDateTime toOffset(LocalDateTime time) {
    return time == null ? null : time.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
