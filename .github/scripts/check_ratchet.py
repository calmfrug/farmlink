#!/usr/bin/env python3
"""기준 대비 새로 더한 줄에서 주석, 검사 억제, 번역투 문구를 막는다. 이미 있는 줄은 보지 않는다(래칫).
이름을 바꾼 파일의 새 줄도 본다. 빌드·lint·타입·CI 설정 파일은 검사를 끄는 설정만 본다.

사용: python3 .github/scripts/check_ratchet.py [--base 기준(기본 origin/main)]
예외: .github/scripts/ratchet-allow.txt 에 "경로<TAB>줄 내용(앞뒤 공백 제외)<TAB>이유"를 한 줄씩 적는다.
      바꿀 수 없는 외부 동작(라이브러리, 프레임워크, 인프라)을 설명하는 주석만 예외로 둔다.
종료: 0 통과, 1 위반, 2 기준을 찾지 못함.
"""
import argparse
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
ALLOW = ROOT / ".github" / "scripts" / "ratchet-allow.txt"

CODE = re.compile(r"^(backend/src/.+\.java|frontend/src/.+\.(ts|tsx)|frontend/e2e/.+\.ts)$")
GENERATED = {"frontend/src/api/schema.d.ts"}
COMMENT = re.compile(r"^\s*(//|/\*|\{/\*|\*(?!\*)(\s|/|$))")
TRAILING_COMMENT = re.compile(r"""^[^"'`]*;\s*//""")
SUPPRESS = [
    (re.compile(r"@Disabled\b"), "@Disabled: 테스트를 끄지 말고 고치거나 지운다"),
    (re.compile(r"eslint-disable"), "eslint-disable: 규칙을 끄지 말고 코드를 고친다"),
    (re.compile(r"@ts-(ignore|expect-error|nocheck)"), "@ts-*: 타입 오류를 고친다"),
    (re.compile(r"""@SuppressWarnings\((?!\s*\{?\s*"(unchecked|rawtypes)"\s*\}?\s*\))"""),
     "@SuppressWarnings: unchecked·rawtypes 말고는 경고 원인을 고친다"),
    (re.compile(r"\b(assumeTrue|assumeFalse|assumingThat)\s*\(|\bAssumptions\b"),
     "assume*: 조건부로 건너뛰지 말고 테스트가 항상 돌게 만든다"),
    (re.compile(r"@(Disabled|Enabled)(If|On)\w*"), "@DisabledIf·@EnabledIf 등: 조건부로 테스트를 끄지 않는다"),
    (re.compile(r"\b(it|test|describe)\.(skip|only|todo|fixme|fail)\b|\bx(it|describe|test)\s*\("),
     "skip·only: 테스트를 끄거나 일부만 돌리지 않는다"),
]
CONFIG_SUPPRESS = [
    (re.compile(r"^backend/(build|settings)\.gradle$"),
     re.compile(r"ignoreFailures|\benabled\s*=\s*false|failOnNoDiscoveredTests\s*=\s*false"
                r"|\bexclude\b(?!\s*\(?\s*(group|module)\s*:)"),
     "build.gradle: 테스트·검사를 끄거나 대상에서 빼지 않는다"),
    (re.compile(r"^frontend/eslint\.config\.\w+$"),
     re.compile(r"""["']off["']|:\s*0\s*[,}\]]|["']warn["']"""),
     "eslint 설정: 규칙을 끄거나 경고로 낮추지 않는다"),
    (re.compile(r"^frontend/tsconfig[\w.]*\.json$"),
     re.compile(r'"(strict|noImplicitAny|strictNullChecks|noUnusedLocals|noUnusedParameters)"\s*:\s*false'),
     "tsconfig: 타입 검사를 끄지 않는다"),
    (re.compile(r"^frontend/vite(st)?\.config\.\w+$"),
     re.compile(r"passWithNoTests|\bexclude\b"),
     "vitest 설정: 테스트를 대상에서 빼지 않는다"),
    (re.compile(r"^\.github/workflows/.+\.ya?ml$"),
     re.compile(r"continue-on-error\s*:\s*true|\|\|\s*true\b"),
     "CI: 실패를 무시하지 않는다"),
]
HANGUL_STRING = re.compile(r"""(["'`])((?:(?!\1).)*[가-힣](?:(?!\1).)*)\1""")
WORDING = [
    (re.compile(r"[을를]\s?통해"), "번역투 '~를 통해'"),
    (re.compile(r"에\s?대해"), "번역투 '~에 대해'"),
    (re.compile(r"라고 할 수 있다"), "번역투 '~라고 할 수 있다'"),
    (re.compile(r"결론적으로"), "번역투 '결론적으로'"),
    (re.compile(r"\s[—–]\s|[가-힣][—–][가-힣]"), "줄표로 문장을 잇지 않는다"),
    (re.compile(r"[가-힣]!"), "감탄 부호 '!'"),
]


def git(*args, cwd=ROOT):
    return subprocess.run(["git", *args], cwd=cwd, capture_output=True, text=True)


def diff_base(base):
    if git("rev-parse", "--verify", "-q", base).returncode != 0:
        return None
    merge_base = git("merge-base", base, "HEAD")
    return merge_base.stdout.strip() if merge_base.returncode == 0 else base


def added_lines(base, cwd=ROOT):
    out = git("diff", "--unified=0", "--no-color", "--diff-filter=AMR", base, "--", cwd=cwd).stdout
    path = None
    for line in out.splitlines():
        if line.startswith("+++ "):
            path = line[6:] if line.startswith("+++ b/") else None
        elif line.startswith("@@"):
            number = int(re.search(r"\+(\d+)", line).group(1))
        elif path and line.startswith("+"):
            yield path, number, line[1:]
            number += 1


def load_allow():
    allowed = set()
    if ALLOW.exists():
        for raw in ALLOW.read_text(encoding="utf-8").splitlines():
            parts = raw.split("\t")
            if len(parts) >= 3 and not raw.startswith("#"):
                allowed.add((parts[0], parts[1].strip()))
    return allowed


def violations(lines, allowed):
    for path, number, text in lines:
        if (path, text.strip()) in allowed:
            continue
        for config, pattern, reason in CONFIG_SUPPRESS:
            if config.match(path) and pattern.search(text):
                yield path, number, text, reason
        if not CODE.match(path) or path in GENERATED:
            continue
        if COMMENT.match(text) or TRAILING_COMMENT.match(text):
            yield path, number, text, "새 주석: 이름·타입·테스트로 옮긴다. 외부 동작 설명이면 .github/scripts/ratchet-allow.txt"
        for pattern, reason in SUPPRESS:
            if pattern.search(text):
                yield path, number, text, reason
        if "/src/test/" in path or path.endswith((".test.ts", ".test.tsx")):
            continue
        for match in HANGUL_STRING.finditer(text):
            for pattern, reason in WORDING:
                if pattern.search(match.group(2)):
                    yield path, number, text, f"{reason} (글쓰기 규칙)"


def main(argv):
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="origin/main")
    base = diff_base(parser.parse_args(argv).base)
    if base is None:
        print("check_ratchet: 기준을 찾지 못했다. git fetch origin main 뒤 다시 돌린다.", file=sys.stderr)
        return 2
    found = list(violations(added_lines(base), load_allow()))
    for path, number, text, reason in found:
        print(f"{path}:{number}: {reason}\n    {text.strip()}")
    print(f"check_ratchet: 새 위반 {len(found)}건")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
