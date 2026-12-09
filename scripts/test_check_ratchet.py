"""check_ratchet.py 테스트. 실행: python3 scripts/test_check_ratchet.py"""
import unittest

from check_ratchet import violations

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


if __name__ == "__main__":
    unittest.main()
