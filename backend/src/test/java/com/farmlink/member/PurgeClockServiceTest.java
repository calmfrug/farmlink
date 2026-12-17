package com.farmlink.member;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.mapper.JobQuestionMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobService;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.mapper.SeekerPostMapper;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.support.OfferCheckers;
import com.farmlink.support.ReportCheckers;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

class PurgeClockServiceTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  @Test
  @DisplayName("[PRV-04] markPurged는 purged_at과 updated_at에 주입한 Clock의 시각을 넣는다")
  void markPurgedRecordsClockTime() {
    MemberMapper mapper = mock(MemberMapper.class);
    MemberService service =
        new MemberService(
            mapper,
            mock(MemberHistoryMapper.class),
            mock(CommonCodeService.class),
            mock(PasswordEncoder.class),
            CLOCK,
            List.of(),
            mock(ApplicationEventPublisher.class));

    service.markPurged(7L);

    verify(mapper).markPurged(7L, NOW);
  }

  @Test
  @DisplayName("[PRV-04] clearPosts는 공고의 updated_at에 주입한 Clock의 시각을 넣는다")
  void clearPostsRecordsClockTime() {
    JobMapper jobMapper = mock(JobMapper.class);
    JobQuestionMapper questionMapper = mock(JobQuestionMapper.class);
    when(jobMapper.findStoredNames(1L)).thenReturn(List.of());
    JobService service =
        new JobService(
            jobMapper,
            questionMapper,
            null,
            null,
            null,
            new StaticListableBeanFactory().getBeanProvider(ApplicationActivityChecker.class),
            OfferCheckers.none(),
            ReportCheckers.none(),
            null,
            mock(ApplicationEventPublisher.class),
            mock(NotificationService.class),
            CLOCK);

    service.clearPosts(List.of(1L));

    verify(jobMapper).clearPost(1L, NOW);
  }

  @Test
  @DisplayName("[PRV-04] clearIntroOf는 구직 글의 updated_at에 주입한 Clock의 시각을 넣는다")
  void clearIntroRecordsClockTime() {
    SeekerPostMapper mapper = mock(SeekerPostMapper.class);
    when(mapper.findIdsByMember(7L)).thenReturn(List.of(3L));
    SeekerPostService service =
        new SeekerPostService(
            mapper,
            mock(com.farmlink.member.service.MemberService.class),
            mock(CommonCodeService.class),
            mock(NotificationService.class),
            CLOCK);

    service.clearIntroOf(7L);

    verify(mapper).clearIntro(3L, NOW);
  }
}
