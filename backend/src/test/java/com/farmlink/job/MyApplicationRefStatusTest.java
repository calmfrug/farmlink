package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.job.dto.MyApplicationRef;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MyApplicationRefStatusTest {

  @Test
  @DisplayName("내 지원 참조의 status는 String이고 허용 값은 지원 상태 enum 값과 같다")
  void statusIsStringWithAllowableValuesOfApplicationStatus() throws Exception {
    var component = MyApplicationRef.class.getRecordComponents()[1];

    assertThat(component.getName()).isEqualTo("status");
    assertThat(component.getType()).isEqualTo(String.class);
    assertThat(component.getAccessor().getAnnotation(Schema.class).allowableValues())
        .containsExactlyElementsOf(
            Arrays.stream(ApplicationStatus.values()).map(Enum::name).toList());
  }
}
