package com.farmlink.member.service;

import com.farmlink.member.AdminProperties;
import com.farmlink.member.DemoProperties;
import com.farmlink.member.domain.EmailNormalizer;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.mapper.MemberMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Comparator;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
@Order(2)
public class DemoSeeder implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);

  private static final String DOMAIN = "demo.local";
  private static final int POSTER_COUNT = 3;
  private static final int WORKER_COUNT = 5;
  private static final String SCRIPTS = "classpath:db/demo/*.sql";

  private final MemberMapper mapper;
  private final PasswordEncoder passwordEncoder;
  private final AdminProperties adminProperties;
  private final DemoProperties demoProperties;
  private final DataSource dataSource;
  private final Clock clock;

  public DemoSeeder(
      MemberMapper mapper,
      PasswordEncoder passwordEncoder,
      AdminProperties adminProperties,
      DemoProperties demoProperties,
      DataSource dataSource,
      Clock clock) {
    this.mapper = mapper;
    this.passwordEncoder = passwordEncoder;
    this.adminProperties = adminProperties;
    this.demoProperties = demoProperties;
    this.dataSource = dataSource;
    this.clock = clock;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (mapper.existsUserWithEmailDomain(DOMAIN)) {
      log.info("데모 시드 회원이 이미 있어 데모 시드를 건너뜁니다.");
      return;
    }
    long adminId = bootstrapAdminId();
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    insertAccounts("poster", "데모구인자", POSTER_COUNT, now);
    insertAccounts("worker", "데모작업자", WORKER_COUNT, now);
    runScripts(adminId);
    log.info("데모 시드를 넣었습니다.");
  }

  private long bootstrapAdminId() {
    Member admin = mapper.findByEmail(EmailNormalizer.normalize(adminProperties.email()));
    if (admin == null || admin.getMemberType() != MemberType.ADMIN) {
      throw new IllegalStateException("ADMIN_EMAIL의 관리자 계정이 없어 데모 시드를 넣을 수 없습니다.");
    }
    return admin.getId();
  }

  private void insertAccounts(String prefix, String name, int count, LocalDateTime now) {
    for (int i = 1; i <= count; i++) {
      mapper.insert(
          Member.create(
              MemberType.USER,
              prefix + i + "@" + DOMAIN,
              passwordEncoder.encode(demoProperties.password()),
              name + i,
              null,
              null,
              now));
    }
  }

  private void runScripts(long adminId) {
    Connection connection = DataSourceUtils.getConnection(dataSource);
    try (PreparedStatement statement = connection.prepareStatement("SET @demo_admin_id = ?")) {
      statement.setLong(1, adminId);
      statement.execute();
      for (Resource script : scripts()) {
        ScriptUtils.executeSqlScript(
            connection, new EncodedResource(script, StandardCharsets.UTF_8));
      }
    } catch (SQLException e) {
      throw new IllegalStateException("데모 시드 실행에 실패했습니다.", e);
    }
  }

  private static Resource[] scripts() {
    try {
      Resource[] scripts = new PathMatchingResourcePatternResolver().getResources(SCRIPTS);
      Arrays.sort(scripts, Comparator.comparing(Resource::getFilename));
      return scripts;
    } catch (IOException e) {
      throw new IllegalStateException("데모 시드 스크립트를 읽지 못했습니다.", e);
    }
  }
}
