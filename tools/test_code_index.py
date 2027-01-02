#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""tools/code_index.py 自检/单元测试（纯 Python，不依赖 Gradle/Android）。

用法：python3 tools/test_code_index.py
"""
import contextlib
import io
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import code_index  # noqa: E402
import yaml  # noqa: E402


def write(path: Path, text: str) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    return path


def module_yaml(module_id: str, owns: list[str], owns_tests: list[str], files: list[dict],
                tests: list[dict] | None = None, forbidden_imports: list[str] | None = None) -> dict:
    d = {
        "module": module_id,
        "title": module_id + " test",
        "status": "verified",
        "scope": {"summary": "test module", "owns": owns, "owns_tests": owns_tests},
        "files": files,
    }
    if tests is not None:
        d["tests"] = tests
    if forbidden_imports:
        d["forbidden_imports"] = forbidden_imports
    return d


class CodeIndexToolTest(unittest.TestCase):
    def setUp(self):
        self.td = tempfile.TemporaryDirectory()
        self.root = Path(self.td.name)
        self.src = "app/src/main/java/com/example"
        self.test = "app/src/test/java/com/example"
        write(self.root / self.src / "A.kt", "package com.example\n\nclass A {\n  fun x() = 1\n}\n")
        write(self.root / self.src / "B.kt", "package com.example\n\nclass B\n")
        write(self.root / self.test / "ATest.kt", "package com.example\n\nclass ATest\n")
        mod = module_yaml(
            "demo",
            ["app/src/main/java/com/example/A.kt", "app/src/main/java/com/example/B.kt"],
            ["app/src/test/java/com/example/*.kt"],
            [
                {"path": f"{self.src}/A.kt", "role": "A role", "entry": ["A"], "invariants": ["A invariant"], "tests": ["ATest"]},
                {"path": f"{self.src}/B.kt", "role": "B role", "entry": ["B"]},
            ],
            [{"name": "demo tests", "paths": [f"{self.test}/*.kt"], "contract": "covers A"}],
        )
        write(self.root / "docs/code-index/demo.yaml", yaml.safe_dump(mod, allow_unicode=True, sort_keys=False))
        code_index.write_index(self.root)

    def tearDown(self):
        self.td.cleanup()

    def test_clean_check_and_index_header(self):
        issues = code_index.check_full(self.root, strict=True)
        self.assertEqual([], issues.errors)
        self.assertEqual([], [w for w in issues.warnings if "[stale-test-glob]" in w or "[missing" in w])
        index = (self.root / "docs/code-index/INDEX.md").read_text(encoding="utf-8")
        self.assertIn("> 状态：自动生成", index)
        self.assertIn("`demo`", index)

    def test_missing_and_stale_and_unowned(self):
        write(self.root / self.src / "C.kt", "package com.example\n\nclass C\n")
        issues = code_index.check_full(self.root, strict=True)
        self.assertTrue(any("[unowned]" in e and "C.kt" in e for e in issues.errors), issues.errors)

        # 把 C 加入 owns 但不加 files 条目 → missing
        p = self.root / "docs/code-index/demo.yaml"
        d = yaml.safe_load(p.read_text(encoding="utf-8"))
        d["scope"]["owns"].append("app/src/main/java/com/example/C.kt")
        write(p, yaml.safe_dump(d, allow_unicode=True, sort_keys=False))
        issues = code_index.check_full(self.root, strict=True)
        self.assertTrue(any("[missing]" in e and "C.kt" in e for e in issues.errors), issues.errors)

        # stale 文件条目（删除 B.kt）
        (self.root / self.src / "B.kt").unlink()
        issues = code_index.check_full(self.root)
        self.assertTrue(any("[stale]" in e and "B.kt" in e for e in issues.errors), issues.errors)

    def test_duplicate_file_entry_and_duplicate_module(self):
        p = self.root / "docs/code-index/demo.yaml"
        d = yaml.safe_load(p.read_text(encoding="utf-8"))
        d["files"].append({"path": f"{self.src}/A.kt", "role": "dup"})
        write(p, yaml.safe_dump(d, allow_unicode=True, sort_keys=False))
        issues = code_index.check_full(self.root)
        self.assertTrue(any("[duplicate]" in e for e in issues.errors), issues.errors)

        # 另一个模块重复登记 A.kt
        write(self.root / "docs/code-index/demo.yaml", yaml.safe_dump(
            module_yaml("demo", [], [], [{"path": f"{self.src}/A.kt", "role": "A"}],
                        [{"name": "t", "paths": [f"{self.test}/*.kt"]}]),
            allow_unicode=True, sort_keys=False))
        write(self.root / "docs/code-index/demo2.yaml", yaml.safe_dump(
            module_yaml("demo2", [], [], [{"path": f"{self.src}/A.kt", "role": "A2"}]),
            allow_unicode=True, sort_keys=False))
        issues = code_index.check_full(self.root)
        self.assertTrue(any("[duplicate] 文件在多个模块登记" in e for e in issues.errors), issues.errors)
        issues = code_index.check_full(self.root)
        self.assertEqual(0, len([e for e in issues.errors if "files[1]" in e]))  # 仅跨模块重复一次

    def test_index_stale_and_lookup(self):
        p = self.root / "docs/code-index/demo.yaml"
        d = yaml.safe_load(p.read_text(encoding="utf-8"))
        d["files"][0]["role"] = "A role changed"
        write(p, yaml.safe_dump(d, allow_unicode=True, sort_keys=False))
        issues = code_index.check_full(self.root)
        self.assertTrue(any("[index]" in e for e in issues.errors), issues.errors)

        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            rc = code_index.lookup(self.root, file_q="A.kt")
        self.assertEqual(0, rc)
        self.assertIn("A role changed", buf.getvalue())

        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            rc = code_index.lookup(self.root, module_q="demo")
        self.assertEqual(0, rc)
        self.assertIn("test module", buf.getvalue())

        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            rc = code_index.lookup(self.root, text_q="invariant")
        self.assertEqual(0, rc)
        self.assertIn("A.kt", buf.getvalue())

        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            rc = code_index.lookup(self.root, file_q="does-not-exist.kt")
        self.assertEqual(1, rc)

    def test_oversized_and_forbidden_import_warning(self):
        big = "package com.example\n\nimport android.os.Bundle\n\nclass Big {\n" + ("  fun a() = 1\n" * 1250) + "}\n"
        write(self.root / self.src / "A.kt", big)
        p = self.root / "docs/code-index/demo.yaml"
        d = yaml.safe_load(p.read_text(encoding="utf-8"))
        d["forbidden_imports"] = ["android."]
        write(p, yaml.safe_dump(d, allow_unicode=True, sort_keys=False))
        code_index.write_index(self.root)
        issues = code_index.check_full(self.root)
        self.assertTrue(any("[dep-direction]" in w and "android.os.Bundle" in w for w in issues.warnings), issues.warnings)
        bigs = code_index.oversized_warnings(self.root, code_index.load_modules(self.root))
        self.assertTrue(any(b["path"].endswith("/A.kt") for b in bigs), bigs)

    def test_git_changed_check(self):
        git_dir = self.root
        subprocess.run(["git", "-C", str(git_dir), "init", "-q"], check=True)
        subprocess.run(["git", "-C", str(git_dir), "config", "user.email", "t@example.com"], check=True)
        subprocess.run(["git", "-C", str(git_dir), "config", "user.name", "t"], check=True)
        # 刻意关闭 status 默认未跟踪展示，验证 ls-files --others 兜底（不受本机/全局 git 配置影响）
        subprocess.run(["git", "-C", str(git_dir), "config", "status.showUntrackedFiles", "no"], check=True)
        subprocess.run(["git", "-C", str(git_dir), "add", "-A"], check=True)
        subprocess.run(["git", "-C", str(git_dir), "commit", "-q", "-m", "base"], check=True)
        base = subprocess.check_output(["git", "-C", str(git_dir), "rev-parse", "HEAD"], text=True).strip()

        # 修改已有源码但不改模块 → 仅警告
        write(self.root / self.src / "A.kt", "package com.example\n\nclass A {\n  fun y() = 2\n}\n")
        ch = code_index.check_changed(self.root, base)
        self.assertFalse(ch.errors, ch.errors)
        self.assertTrue(any("[changed]" in w and "A.kt" in w for w in ch.warnings), ch.warnings)

        # 新增源码但不改模块 → 错误
        write(self.root / self.src / "New.kt", "package com.example\n\nclass New\n")
        ch = code_index.check_changed(self.root, base)
        self.assertTrue(any("未归属" in e or "未登记" in e for e in ch.errors), ch.errors)

        # 新增源码 + 同模块 yaml 更新 + 索引更新 → 通过
        p = self.root / "docs/code-index/demo.yaml"
        d = yaml.safe_load(p.read_text(encoding="utf-8"))
        d["scope"]["owns"].append("app/src/main/java/com/example/New.kt")
        d["files"].append({"path": f"{self.src}/New.kt", "role": "New role"})
        write(p, yaml.safe_dump(d, allow_unicode=True, sort_keys=False))
        code_index.write_index(self.root)
        ch = code_index.check_changed(self.root, base)
        self.assertFalse(ch.errors, ch.errors)
        subprocess.run(["git", "-C", str(git_dir), "add", "-A"], check=True)
        subprocess.run(["git", "-C", str(git_dir), "commit", "-q", "-m", "add New"], check=True)
        base2 = subprocess.check_output(["git", "-C", str(git_dir), "rev-parse", "HEAD"], text=True).strip()

        # 删除源码但不改模块 → 错误（stale + changed）
        (self.root / self.src / "New.kt").unlink()
        ch = code_index.check_changed(self.root, base2)
        self.assertTrue(any("New.kt" in e for e in ch.errors), ch.errors)

    def test_change_check_bad_base(self):
        ch = code_index.check_changed(self.root, "no-such-ref")
        self.assertTrue(any("[git]" in e for e in ch.errors), ch.errors)


if __name__ == "__main__":
    unittest.main(verbosity=2)
