"""check_traceability.py의 trace-pending 처리 테스트. 실행: python3 .github/scripts/test_check_traceability.py"""
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "check_traceability.py"
HEADER = "# local-docs/PRD.md에서 생성. 직접 고치지 말 것\n"


class TracePendingTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        gh = self.root / ".github"
        (gh / "scripts").mkdir(parents=True)
        shutil.copy(SCRIPT, gh / "scripts" / SCRIPT.name)
        (gh / "requirement-ids.txt").write_text(HEADER + "AAA-01\tP1\nAAA-02\tP1\n", encoding="utf-8")
        (gh / "trace-enforce").write_text("enforce\n", encoding="utf-8")
        test_dir = self.root / "backend" / "src" / "test"
        test_dir.mkdir(parents=True)
        (test_dir / "ATest.java").write_text('@DisplayName("[AAA-01] 됨")\n', encoding="utf-8")

    def tearDown(self):
        shutil.rmtree(self.root)

    def run_check(self, *args):
        return subprocess.run([sys.executable, str(self.root / ".github" / "scripts" / SCRIPT.name), *args],
                              cwd=self.root, capture_output=True, text=True)

    def pending(self, text):
        (self.root / ".github" / "trace-pending").write_text(text, encoding="utf-8")

    def test_missing_p1_fails_without_pending(self):
        self.assertEqual(1, self.run_check().returncode)

    def test_pending_p1_is_not_enforced(self):
        self.pending("# 주석\nAAA-02\n")
        result = self.run_check()
        self.assertEqual(0, result.returncode, result.stdout)
        self.assertIn("AAA-02", result.stdout)

    def test_pending_id_with_test_must_be_removed(self):
        self.pending("AAA-01\nAAA-02\n")
        result = self.run_check()
        self.assertEqual(1, result.returncode)
        self.assertIn("그 줄을 지운다: AAA-01", result.stdout)

    def test_unknown_pending_id_must_be_removed(self):
        self.pending("AAA-02\nZZZ-09\n")
        self.assertEqual(1, self.run_check().returncode)

    def test_ids_check_ignores_pending(self):
        self.pending("AAA-02\n")
        self.assertEqual(1, self.run_check("--ids", "AAA-02").returncode)


if __name__ == "__main__":
    unittest.main()
