package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.fakea.mapper.FakeLockMapper;
import com.farmlink.fakea.service.LockProbeDirectCaller;
import com.farmlink.fakea.service.LockProbeServiceCaller;
import com.farmlink.fakea.service.LockWithoutProbeCaller;
import com.farmlink.fakea.service.LockingService;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LockProbeCoverageTest {

  private static final Path ALLOW = Path.of("src/test/resources/architecture/lock-probe-allow.txt");
  private static final String FOR_UPDATE =
      FakeLockMapper.class.getName() + ".findByIdForUpdate(long)";
  private static final String FOR_SHARE =
      FakeLockMapper.class.getName() + ".findByIdForShare(long)";

  @Test
  @DisplayName("매퍼의 잠금 문은 LockProbe로 잠금을 확인하는 테스트가 부른다")
  void everyMapperLockIsProbed() throws IOException {
    List<String> unprobed = LockProbeCoverageRule.unprobedLocks(production(), tests());
    Set<String> allowed = allowed();

    assertThat(unprobed.stream().filter(name -> !allowed.contains(name)).toList())
        .as(
            "트랜잭션 안에서 이 잠금 문(또는 그것을 부르는 서비스 메서드)을 부른 뒤, 같은 테스트 메서드에서"
                + " new LockProbe().assertExclusive(\"테이블\", id)(FOR UPDATE) 또는 assertShared(FOR SHARE)로"
                + " 다른 연결이 그 행을 잡지 못하는지 단언하세요. 예: BlockMapperLockTest."
                + " 동시성 테스트는 앞선 잠금이 줄을 세우면 이 잠금 절을 지워도 통과합니다(#196)")
        .isEmpty();
    assertThat(allowed.stream().filter(name -> !unprobed.contains(name)).sorted().toList())
        .as("이제 LockProbe 테스트가 있습니다. %s에서 이 줄을 지우세요", ALLOW)
        .isEmpty();
  }

  @Test
  @DisplayName("LockProbe를 쓰는 테스트 메서드가 잠금 문을 직접 부르거나 서비스를 거쳐 부르면 덮인다")
  void probedDirectlyOrThroughService() {
    JavaClasses production =
        new ClassFileImporter().importClasses(FakeLockMapper.class, LockingService.class);
    JavaClasses tests =
        new ClassFileImporter()
            .importClasses(LockProbeDirectCaller.class, LockProbeServiceCaller.class);

    assertThat(LockProbeCoverageRule.unprobedLocks(production, tests)).isEmpty();
  }

  @Test
  @DisplayName("LockProbe가 없는 테스트 메서드와 mock 검증으로만 부른 잠금 문은 덮이지 않고, 잠금 이름이 아닌 메서드는 대상이 아니다")
  void unprobedLocksAreViolations() {
    JavaClasses production = new ClassFileImporter().importClasses(FakeLockMapper.class);
    JavaClasses tests = new ClassFileImporter().importClasses(LockWithoutProbeCaller.class);

    assertThat(LockProbeCoverageRule.unprobedLocks(production, tests))
        .containsExactly(FOR_SHARE, FOR_UPDATE);
  }

  private static JavaClasses production() {
    return new ClassFileImporter()
        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
        .importPackages("com.farmlink");
  }

  private static JavaClasses tests() {
    return new ClassFileImporter()
        .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
        .importPackages("com.farmlink");
  }

  private static Set<String> allowed() throws IOException {
    Set<String> names = new HashSet<>();
    for (String line : Files.readAllLines(ALLOW)) {
      if (!line.isBlank() && !line.startsWith("#")) {
        names.add(line.split("\t")[0]);
      }
    }
    return names;
  }
}
