package com.farmlink.architecture;

import java.nio.file.Path;
import java.util.regex.Pattern;

final class BeanOverrideRule {

  static final Path SHARED_BASE =
      Path.of("src/test/java/com/farmlink/support/SpyBeansIntegrationTestBase.java");

  private static final Pattern OVERRIDE =
      Pattern.compile("@(?:[\\w.]+\\.)?(MockitoBean|MockitoSpyBean|TestBean)\\b");

  private BeanOverrideRule() {}

  static boolean violates(Path file, String source) {
    return !file.equals(SHARED_BASE) && OVERRIDE.matcher(source).find();
  }
}
