#!/usr/bin/env python3
"""CI가 backend 테스트를 여러 러너로 나눠 돌릴 때 쓴다. 목록은 소스에서 만들므로 새 테스트도 자동으로 들어간다.

사용:
  scripts/backend_test_shard.py args <번호> <전체>    그 러너가 돌릴 Gradle --tests 인자를 출력한다
  scripts/backend_test_shard.py check <결과 폴더>...  러너별 결과 XML을 모아 모든 테스트 클래스가 한 러너에서만 돌았는지 본다
종료: 0 통과, 1 빠지거나 겹친 클래스가 있음, 2 사용법
"""
import re
import sys
from pathlib import Path

SOURCES = Path(__file__).resolve().parent.parent / "backend" / "src" / "test" / "java"
TEST = re.compile(r"@(Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate|ArchTest)\b")


def test_classes(root=SOURCES):
    found = []
    for path in sorted(root.rglob("*.java")):
        text = path.read_text(encoding="utf-8")
        if re.search(rf"\babstract\s+class\s+{path.stem}\b", text):
            continue
        inherits = re.search(rf"\bclass\s+{path.stem}\s+extends\s+\w+TestBase\b", text)
        if TEST.search(text) or inherits:
            found.append(".".join(path.relative_to(root).with_suffix("").parts))
    return found


def shard(classes, index, total):
    return classes[index - 1::total]


def ran(result_dir):
    names = (path.name[len("TEST-"):-len(".xml")] for path in Path(result_dir).rglob("TEST-*.xml"))
    return {name.split("$")[0] for name in names}


def problems(classes, runs):
    counts = {name: sum(name in run for run in runs) for name in set(classes).union(*runs)}
    missing = sorted(name for name, count in counts.items() if count == 0)
    repeated = sorted(name for name, count in counts.items() if count > 1)
    unknown = sorted(set(counts) - set(classes))
    return [f"돌지 않음: {n}" for n in missing] + [f"여러 러너에서 돎: {n}" for n in repeated] + [
        f"목록에 없음: {n}" for n in unknown]


def main(argv):
    if len(argv) == 3 and argv[0] == "args" and argv[1].isdigit() and argv[2].isdigit():
        index, total = int(argv[1]), int(argv[2])
        if 1 <= index <= total:
            print(" ".join(f"--tests {name}" for name in shard(test_classes(), index, total)))
            return 0
    if len(argv) >= 2 and argv[0] == "check":
        classes = test_classes()
        found = problems(classes, [ran(path) for path in argv[1:]])
        print("\n".join(found + [f"backend_test_shard: 테스트 클래스 {len(classes)}개, 문제 {len(found)}건"]))
        return 1 if found or not classes else 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
