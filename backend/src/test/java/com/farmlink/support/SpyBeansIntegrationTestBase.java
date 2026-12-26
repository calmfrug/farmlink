package com.farmlink.support;

import com.farmlink.admin.service.AdminStatsService;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.service.DailyBatchTasks;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.common.security.LoginSessionHandler;
import com.farmlink.common.security.MemberSessionExpirer;
import com.farmlink.grade.service.GradeService;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.JobService;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.notification.mapper.NotificationMapper;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.mapper.SeekerPostMapper;
import com.farmlink.seeker.service.JobOfferService;
import com.farmlink.settlement.mapper.SettlementMapper;
import com.farmlink.weather.mapper.WeatherMapper;
import com.farmlink.weather.service.FakeForecastClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Comparator;
import java.util.stream.Stream;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

public abstract class SpyBeansIntegrationTestBase extends IntegrationTestBase {

  protected static final Path UPLOAD_DIR = createUploadDir();

  @MockitoSpyBean protected PasswordEncoder passwordEncoder;
  @MockitoSpyBean protected MemberSessionExpirer expirer;
  @MockitoSpyBean protected LoginSessionHandler loginSessionHandler;
  @MockitoSpyBean protected Clock clock;
  @MockitoSpyBean protected FileStorage fileStorage;
  @MockitoSpyBean protected JobMapper jobMapper;
  @MockitoSpyBean protected MemberMapper memberMapper;
  @MockitoSpyBean protected MemberHistoryMapper memberHistoryMapper;
  @MockitoSpyBean protected PhoneCipher phoneCipher;
  @MockitoSpyBean protected SettlementMapper settlementMapper;
  @MockitoSpyBean protected ApplicationMapper applicationMapper;
  @MockitoSpyBean protected ApplicationService applicationService;
  @MockitoSpyBean protected DailyBatchTasks dailyBatchTasks;
  @MockitoSpyBean protected JobService jobService;
  @MockitoSpyBean protected GradeService gradeService;
  @MockitoSpyBean protected AdminStatsService adminStatsService;
  @MockitoSpyBean protected NotificationMapper notificationMapper;
  @MockitoSpyBean protected NotificationService notificationService;
  @MockitoSpyBean protected SeekerPostMapper seekerPostMapper;
  @MockitoSpyBean protected JobOfferService jobOfferService;
  @MockitoSpyBean protected WeatherMapper weatherMapper;
  @MockitoSpyBean protected FakeForecastClient fakeForecastClient;

  @DynamicPropertySource
  static void uploadDirProperty(DynamicPropertyRegistry registry) {
    registry.add("farmlink.upload-dir", UPLOAD_DIR::toString);
  }

  protected static void emptyUploadDir() {
    try (Stream<Path> paths = Files.walk(UPLOAD_DIR)) {
      paths
          .sorted(Comparator.reverseOrder())
          .filter(path -> !path.equals(UPLOAD_DIR))
          .forEach(SpyBeansIntegrationTestBase::delete);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void delete(Path path) {
    try {
      Files.delete(path);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static Path createUploadDir() {
    try {
      Path dir = Files.createTempDirectory("farmlink-uploads");
      Runtime.getRuntime().addShutdownHook(new Thread(() -> deleteQuietly(dir)));
      return dir;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void deleteQuietly(Path dir) {
    try (Stream<Path> paths = Files.walk(dir)) {
      paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
    } catch (IOException ignored) {
    }
  }
}
