#!/usr/bin/env python3
import tempfile
import unittest
from pathlib import Path

from backend_test_shard import problems, shard, test_classes as find_classes


class BackendTestShardTest(unittest.TestCase):
    def test_every_class_is_in_exactly_one_shard(self):
        classes = find_classes()
        for total in (1, 2, 3, 6):
            with self.subTest(total=total):
                parts = [name for i in range(1, total + 1) for name in shard(classes, i, total)]
                self.assertEqual(sorted(classes), sorted(parts))

    def classes_of(self, files):
        with tempfile.TemporaryDirectory() as tmp:
            for name, text in files.items():
                path = Path(tmp, f"{name}.java")
                path.parent.mkdir(exist_ok=True)
                path.write_text(text, encoding="utf-8")
            return find_classes(Path(tmp))

    def test_inherited_tests_are_found(self):
        files = {
            "OfferApiBase": "abstract class OfferApiBase {\n  @Test\n  void a() {}\n}",
            "MiddleBase": "abstract class MiddleBase extends pkg.OfferApiBase {}",
            "OfferTest": "class OfferTest extends MiddleBase {}",
            "Contract": "interface Contract {\n  @Test\n  default void a() {}\n}",
            "ContractTest": "class ContractTest implements Contract {}",
        }
        self.assertEqual(["ContractTest", "OfferTest"], self.classes_of(files))

    def test_test_class_without_known_tests_stops(self):
        with self.assertRaises(SystemExit):
            self.classes_of({"OddTest": "class OddTest {\n  @CustomTest\n  void a() {}\n}"})

    def test_same_name_in_two_packages_stops(self):
        with self.assertRaises(SystemExit):
            self.classes_of({"a/SameTest": "class SameTest {\n  @Test\n  void a() {}\n}",
                             "b/SameTest": "class SameTest {\n  @Test\n  void a() {}\n}"})

    def test_annotation_in_string_is_ignored(self):
        self.assertEqual([], self.classes_of({"Rule": 'class Rule {\n  String a = "@Test";\n}'}))

    def test_complete_run_passes(self):
        self.assertEqual([], problems(["a.A", "a.B"], [{"a.A"}, {"a.B"}]))

    def test_missing_repeated_and_unknown_classes_are_reported(self):
        self.assertEqual(["돌지 않음: a.B"], problems(["a.A", "a.B"], [{"a.A"}, set()]))
        self.assertEqual(["여러 러너에서 돎: a.A"], problems(["a.A"], [{"a.A"}, {"a.A"}]))
        self.assertEqual(["목록에 없음: a.C"], problems(["a.A"], [{"a.A"}, {"a.C"}]))


if __name__ == "__main__":
    unittest.main()
