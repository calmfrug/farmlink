package com.farmlink.seeker.service;

import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.block.NoMemberBlockPolicy;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.rating.RatingAverage;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.seeker.domain.FavoriteWorker;
import com.farmlink.seeker.domain.FavoriteWorkerRow;
import com.farmlink.seeker.dto.FavoriteState;
import com.farmlink.seeker.dto.FavoriteWorkerItem;
import com.farmlink.seeker.dto.JobOfferItem;
import com.farmlink.seeker.dto.JobOfferRequest;
import com.farmlink.seeker.dto.SeekerSummary;
import com.farmlink.seeker.mapper.FavoriteWorkerMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FavoriteWorkerService {

  private static final String SELF = "나는 담을 수 없어요.";
  private static final String NOT_ACTIVE = "지금은 담을 수 없는 작업자예요.";
  private static final String NO_COMPLETED = "함께 일을 마친 작업자만 담을 수 있어요.";
  private static final String BLOCKED = "차단 관계인 회원은 담을 수 없어요.";
  private static final String DUPLICATE = "이미 담은 작업자예요.";

  private final FavoriteWorkerMapper mapper;
  private final MemberService memberService;
  private final JobOfferService jobOfferService;
  private final MemberBlockPolicy blockPolicy;
  private final Clock clock;

  public FavoriteWorkerService(
      FavoriteWorkerMapper mapper,
      MemberService memberService,
      JobOfferService jobOfferService,
      ObjectProvider<MemberBlockPolicy> blockPolicy,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.jobOfferService = jobOfferService;
    this.blockPolicy = blockPolicy.getIfAvailable(NoMemberBlockPolicy::new);
    this.clock = clock;
  }

  @Transactional
  public JobOfferItem offer(Long workerId, Long posterId, JobOfferRequest request) {
    if (!mapper.existsFavorite(posterId, workerId)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return jobOfferService.offerWithoutSeekerPost(workerId, posterId, request);
  }

  @Transactional
  public FavoriteWorkerItem add(Long posterId, Long workerId) {
    List<MemberLock> locks = memberService.lockForShare(List.of(posterId, workerId), posterId);
    LocalDateTime now = now();
    MemberLock worker =
        locks.stream().filter(lock -> lock.id().equals(workerId)).findFirst().orElse(null);
    if (worker == null || worker.memberType() == MemberType.ADMIN) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (workerId.equals(posterId)) {
      throw invalidState(SELF);
    }
    if (worker.status() != MemberStatus.ACTIVE) {
      throw invalidState(NOT_ACTIVE);
    }
    if (!mapper.existsCompletedApplication(posterId, workerId)) {
      throw invalidState(NO_COMPLETED);
    }
    if (blockPolicy.isBlocked(posterId, workerId)) {
      throw new BusinessException(ErrorCode.BLOCKED, BLOCKED);
    }
    FavoriteWorker favoriteWorker = FavoriteWorker.of(posterId, workerId, now);
    try {
      mapper.insert(favoriteWorker);
    } catch (DuplicateKeyException e) {
      throw new BusinessException(ErrorCode.DUPLICATE, DUPLICATE);
    }
    return toItem(mapper.findRowById(favoriteWorker.getId(), now.toLocalDate()));
  }

  @Transactional
  public void remove(Long posterId, Long workerId) {
    Long id = mapper.findId(posterId, workerId);
    if (id == null || mapper.deleteById(id) == 0) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void deleteOf(Long memberId) {
    for (Long id : mapper.findIdsByMember(memberId)) {
      mapper.deleteById(id);
    }
  }

  @Transactional(readOnly = true)
  public FavoriteState getState(Long posterId, Long workerId) {
    MemberLock worker = mapper.findMember(workerId);
    if (worker == null || worker.memberType() == MemberType.ADMIN) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (mapper.existsFavorite(posterId, workerId)) {
      return new FavoriteState(false, true);
    }
    boolean eligible =
        !workerId.equals(posterId)
            && worker.status() == MemberStatus.ACTIVE
            && mapper.existsCompletedApplication(posterId, workerId)
            && !mapper.existsActiveBlock(posterId, workerId);
    return new FavoriteState(eligible, false);
  }

  @Transactional(readOnly = true)
  public PageResponse<FavoriteWorkerItem> list(Long posterId, PageRequest page) {
    LocalDate today = LocalDate.now(clock);
    List<FavoriteWorkerItem> content =
        mapper.findRows(posterId, today, page.size(), page.offset()).stream()
            .map(this::toItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countRows(posterId));
  }

  private FavoriteWorkerItem toItem(FavoriteWorkerRow row) {
    SeekerSummary worker =
        new SeekerSummary(
            row.workerId(),
            row.workerName(),
            row.workerGradeCode(),
            RatingAverage.of(row.workerRatingSum(), row.workerReviewCount()),
            row.workerCompletedCount(),
            row.workerNoShowCount90d());
    return new FavoriteWorkerItem(
        worker,
        row.workerStatus(),
        row.workerStatus() == MemberStatus.ACTIVE,
        row.togetherCount(),
        row.lastWorkedOn(),
        row.favoritedAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime());
  }

  private static BusinessException invalidState(String message) {
    return new BusinessException(ErrorCode.INVALID_STATE, message);
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }
}
