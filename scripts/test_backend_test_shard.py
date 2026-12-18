#!/usr/bin/env python3
import unittest

from backend_test_shard import problems, shard, test_classes as find_classes


class BackendTestShardTest(unittest.TestCase):
    def test_every_class_is_in_exactly_one_shard(self):
        classes = find_classes()
        for total in (1, 2, 3):
            with self.subTest(total=total):
                parts = [name for i in range(1, total + 1) for name in shard(classes, i, total)]
                self.assertEqual(sorted(classes), sorted(parts))

    def test_complete_run_passes(self):
        self.assertEqual([], problems(["a.A", "a.B"], [{"a.A"}, {"a.B"}]))

    def test_missing_repeated_and_unknown_classes_are_reported(self):
        self.assertEqual(["돌지 않음: a.B"], problems(["a.A", "a.B"], [{"a.A"}, set()]))
        self.assertEqual(["여러 러너에서 돎: a.A"], problems(["a.A"], [{"a.A"}, {"a.A"}]))
        self.assertEqual(["목록에 없음: a.C"], problems(["a.A"], [{"a.A"}, {"a.C"}]))


if __name__ == "__main__":
    unittest.main()
