"""check_ratchet.py 테스트. 실행: python3 .github/scripts/test_check_ratchet.py"""
import subprocess
import tempfile
import unittest
from pathlib import Path

from check_ratchet import added_lines, violations

MAIN = "backend/src/main/java/com/farmlink/job/service/JobService.java"
TEST = "backend/src/test/java/com/farmlink/job/JobServiceTest.java"
TSX = "frontend/src/pages/JobList.tsx"


def reasons(path, text, allowed=frozenset()):
    return [v[3] for v in violations([(path, 1, text)], set(allowed))]


class RatchetTest(unittest.TestCase):
    def test_new_comment_lines_are_flagged(self):
        for text in ("    // 마감 확인", "  /** 공고 */", "   * 설명", "    int a = 1; // 이유", "  {/* 주석 */}"):
            with self.subTest(text=text):
                self.assertTrue(any(r.startswith("새 주석") for r in reasons(MAIN, text)))

    def test_code_that_looks_like_comment_is_not_flagged(self):
        for text in ('    String url = "http://x";', '    .securityMatcher("/api/**")', "    return a * b;", "    **/"):
            with self.subTest(text=text):
                self.assertEqual([], [r for r in reasons(MAIN, text) if r.startswith("새 주석")])

    def test_allowlisted_comment_passes(self):
        text = "    // MockMvc는 Set-Cookie를 쓰지 않는다."
        self.assertEqual([], reasons(TEST, text, {(TEST, text.strip())}))

    def test_suppressions_are_flagged(self):
        self.assertIn("@Disabled", reasons(TEST, "  @Disabled")[0])
        self.assertIn("eslint-disable", reasons(TSX, "  // eslint-disable-next-line")[-1])
        self.assertIn("@ts-*", reasons(TSX, "  // @ts-expect-error")[-1])
        self.assertIn("@SuppressWarnings", reasons(MAIN, '  @SuppressWarnings("deprecation")')[0])

    def test_unchecked_generic_suppression_passes(self):
        self.assertEqual([], reasons(TEST, '  @SuppressWarnings("unchecked")'))
        self.assertEqual([], reasons(MAIN, '  @SuppressWarnings("rawtypes")'))

    def test_wording_in_korean_strings_is_flagged(self):
        self.assertIn("통해", reasons(MAIN, '  String m = "이메일을 통해 인증합니다.";')[0])
        self.assertIn("!", reasons(TSX, "  <p>{'저장했습니다!'}</p>")[0])
        self.assertIn("줄표", reasons(TSX, '  const t = "공고 — 마감";')[0])

    def test_wording_outside_strings_and_in_tests_passes(self):
        self.assertEqual([], reasons(MAIN, "  if (!closed) {"))
        self.assertEqual([], reasons(TEST, '  @DisplayName("공고에 대해 지원하면 201이다")'))
        self.assertEqual([], reasons("docs/README.md", "이것을 통해"))

    def test_generated_api_types_are_not_code(self):
        for text in ("    /** @description 공고 ID */", "     * Format: int64"):
            with self.subTest(text=text):
                self.assertEqual([], reasons("frontend/src/api/schema.d.ts", text))
        self.assertTrue(reasons("frontend/src/api/client.d.ts", "    /** 설명 */"))

    def test_conditional_skips_are_flagged(self):
        for text in ('    assumeTrue(ready, "x");', "import org.junit.jupiter.api.Assumptions;",
                     '  @DisabledIfEnvironmentVariable(named = "CI", matches = "true")',
                     '  @EnabledOnOs(OS.LINUX)'):
            with self.subTest(text=text):
                self.assertTrue(reasons(TEST, text))
        for text in ("  it.skip('목록', () => {});", "  describe.only('목록', () => {});", "  xit('목록', () => {});"):
            with self.subTest(text=text):
                self.assertTrue(any("skip" in r for r in reasons("frontend/src/pages/JobList.test.tsx", text)))
        self.assertEqual([], reasons(MAIN, "    return ids.stream().skip(1).toList();"))

    def test_e2e_specs_are_checked(self):
        for text in ("test.only('흐름', async () => {});", "test.skip('흐름', async () => {});",
                     "test.describe.only('흐름', () => {});", "test.fixme('흐름', async () => {});",
                     "test.fail('흐름', async () => {});"):
            with self.subTest(text=text):
                self.assertTrue(any("skip" in r for r in reasons("frontend/e2e/tests/core-flow.spec.ts", text)))

    def test_config_files_that_turn_off_checks_are_flagged(self):
        cases = [
            ("backend/build.gradle", "    ignoreFailures = true"),
            ("backend/build.gradle", "        exclude '**/*ConcurrencyTest*'"),
            ("frontend/eslint.config.js", "      '@typescript-eslint/no-explicit-any': 'off',"),
            ("frontend/tsconfig.app.json", '    "strict": false,'),
            ("frontend/vite.config.ts", "    passWithNoTests: true,"),
            (".github/workflows/ci.yml", "        continue-on-error: true"),
            (".github/workflows/ci.yml", "        run: ./gradlew test || true"),
        ]
        for path, text in cases:
            with self.subTest(path=path, text=text):
                self.assertTrue(reasons(path, text))
        self.assertEqual([], reasons("backend/build.gradle", "    useJUnitPlatform()"))
        self.assertEqual([], reasons(".github/workflows/ci.yml", "        run: ./gradlew test"))

    def test_gradle_dependency_excludes_pass(self):
        cases = [
            "    exclude group: 'org.asynchttpclient', module: 'async-http-client'",
            "    exclude group: 'org.asynchttpclient'",
            "    exclude module: 'async-http-client'",
            "    exclude(group: 'org.asynchttpclient', module: 'async-http-client')",
        ]
        for text in cases:
            with self.subTest(text=text):
                self.assertEqual([], reasons("backend/build.gradle", text))

    def test_gradle_test_excludes_are_flagged(self):
        cases = [
            "        exclude '**/*ConcurrencyTest*'",
            "        exclude('**/*ConcurrencyTest*')",
            '        exclude "**/group/*Test*"',
            "        exclude group: 'g', module: 'm'; exclude '**/*ConcurrencyTest*'",
        ]
        for text in cases:
            with self.subTest(text=text):
                self.assertTrue(reasons("backend/build.gradle", text))

    def test_renamed_file_lines_are_checked(self):
        with tempfile.TemporaryDirectory() as tmp:
            def run(*args):
                subprocess.run(["git", *args], cwd=tmp, check=True, capture_output=True)
            run("init", "-q")
            run("config", "user.email", "t@example.com")
            run("config", "user.name", "t")
            old = Path(tmp, "backend/src/test/java/A.java")
            old.parent.mkdir(parents=True)
            old.write_text("".join(f"class A {{ int f{i}; }}\n" for i in range(20)))
            run("add", ".")
            run("commit", "-qm", "base")
            base = subprocess.run(["git", "rev-parse", "HEAD"], cwd=tmp, capture_output=True, text=True).stdout.strip()
            run("mv", "backend/src/test/java/A.java", "backend/src/test/java/B.java")
            new = Path(tmp, "backend/src/test/java/B.java")
            new.write_text(new.read_text() + "  @Disabled\n")
            run("add", ".")
            run("commit", "-qm", "rename")
            lines = list(added_lines(base, cwd=tmp))
            self.assertIn(("backend/src/test/java/B.java", 21, "  @Disabled"), lines)
            self.assertTrue(list(violations(lines, set())))


if __name__ == "__main__":
    unittest.main()
