package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.fakea.mapper.LockedWriteMapper;
import com.farmlink.fakea.service.LockedWriteCaller;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LockedWriteCallerTest {

  @Test
  @DisplayName("운영 코드는 매퍼의 *Locked 메서드를 같은 메서드의 앞선 줄에서 같은 매퍼의 *ForUpdate 호출 뒤에만 부른다")
  void realCodeLocksBeforeLockedWrite() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(LockedWriteCallerRule.violations(production)).isEmpty();
  }

  @Test
  @DisplayName("가짜 호출자가 잠금 없이 부르거나 잠금을 뒤에 두고 부르면 위반이고, 앞선 줄에서 잠그면 통과한다")
  void fakeCallerViolations() {
    JavaClasses classes =
        new ClassFileImporter().importClasses(LockedWriteMapper.class, LockedWriteCaller.class);
    String caller = LockedWriteCaller.class.getName();

    assertThat(LockedWriteCallerRule.violations(classes))
        .extracting(violation -> {
          String head = violation.substring(0, violation.indexOf(' '));
          return head.substring(0, head.lastIndexOf(':'));
        })
        .containsExactlyInAnyOrder(caller + "#withoutLock", caller + "#lockAfterUpdate");
    assertThat(LockedWriteCallerRule.violations(classes))
        .noneMatch(violation -> violation.startsWith(caller + "#allowed"));
  }
}
