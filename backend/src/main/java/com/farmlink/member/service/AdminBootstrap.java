package com.farmlink.member.service;

import com.farmlink.member.AdminProperties;
import com.farmlink.member.domain.EmailNormalizer;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.mapper.MemberMapper;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(1)
public class AdminBootstrap implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

  private final MemberMapper mapper;
  private final PasswordEncoder passwordEncoder;
  private final Validator validator;
  private final AdminProperties properties;
  private final Clock clock;

  public AdminBootstrap(
      MemberMapper mapper,
      PasswordEncoder passwordEncoder,
      Validator validator,
      AdminProperties properties,
      Clock clock) {
    this.mapper = mapper;
    this.passwordEncoder = passwordEncoder;
    this.validator = validator;
    this.properties = properties;
    this.clock = clock;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (mapper.existsByMemberType(MemberType.ADMIN)) {
      return;
    }
    if (isBlank(properties.email()) || isBlank(properties.password())) {
      if (properties.required()) {
        throw new IllegalStateException("관리자 계정이 없어 ADMIN_EMAIL과 ADMIN_PASSWORD가 필요합니다.");
      }
      log.warn("ADMIN_EMAIL 또는 ADMIN_PASSWORD가 없어 관리자 부트스트랩을 건너뜁니다.");
      return;
    }
    String email = EmailNormalizer.normalize(properties.email());
    requireValid("email", email, "ADMIN_EMAIL이 이메일 형식이 아닙니다.");
    if (mapper.existsByEmail(email)) {
      log.info("ADMIN_EMAIL과 같은 이메일의 회원이 이미 있어 관리자 부트스트랩을 건너뜁니다.");
      return;
    }
    requireValid("password", properties.password(), "ADMIN_PASSWORD가 비밀번호 규칙을 어깁니다.");

    Member admin =
        Member.newAdmin(
            email,
            passwordEncoder.encode(properties.password()),
            properties.forcePasswordChange(),
            LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
    mapper.insert(admin);
    log.info("관리자 계정을 만들었습니다. memberId={}", admin.getId());
  }

  private void requireValid(String field, String value, String message) {
    if (!validator.validateValue(SignupRequest.class, field, value).isEmpty()) {
      throw new IllegalStateException(message);
    }
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
