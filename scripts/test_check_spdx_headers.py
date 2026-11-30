"""Unit tests for scripts/check-spdx-headers.py."""
import importlib.util
import tempfile
import unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("check_spdx_headers", Path(__file__).with_name("check-spdx-headers.py"))
SPDX = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(SPDX)


class CheckSpdxHeadersTest(unittest.TestCase):
    def test_compliant_and_missing_files_are_detected(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            good = root / "rdf/core/src/main/kotlin/Good.kt"
            bad = root / "rdf/core/src/test/java/Bad.java"
            jmh_bad = root / "benchmarks/shacl/jmh/src/jmh/java/Bench.java"
            launcher_good = root / "rdf/cli/src/launcher/java/Launcher.java"
            ignored_build = root / "rdf/core/build/generated/src/main/kotlin/Gen.kt"
            ignored_gradle = root / "rdf/core/.gradle/src/main/kotlin/Cache.kt"
            ignored_bin = root / "rdf/core/bin/src/main/kotlin/Eclipse.kt"
            ignored_res = root / "rdf/core/src/test/resources/Fixture.java"
            for path in (
                good,
                bad,
                jmh_bad,
                launcher_good,
                ignored_build,
                ignored_gradle,
                ignored_bin,
                ignored_res,
            ):
                path.parent.mkdir(parents=True, exist_ok=True)
            good.write_text(f"{SPDX.SPDX_HEADER}\npackage example\n", encoding="utf-8")
            bad.write_text("package example;\nclass Bad {}\n", encoding="utf-8")
            jmh_bad.write_text("class Bench {}\n", encoding="utf-8")
            launcher_good.write_text(f"{SPDX.SPDX_HEADER}\nclass Launcher {{}}\n", encoding="utf-8")
            ignored_build.write_text("class Gen\n", encoding="utf-8")
            ignored_gradle.write_text("class Cache\n", encoding="utf-8")
            ignored_bin.write_text("class Eclipse\n", encoding="utf-8")
            ignored_res.write_text("class Fixture {}\n", encoding="utf-8")

            total, missing = SPDX.check(root, fix=False)
            self.assertEqual(total, 4)
            self.assertEqual(
                missing,
                [
                    "benchmarks/shacl/jmh/src/jmh/java/Bench.java",
                    "rdf/core/src/test/java/Bad.java",
                ],
            )
            self.assertEqual(SPDX.main([str(root)]), 1)

    def test_fix_mode_adds_header_and_preserves_line_endings(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            lf_file = root / "mod/src/main/kotlin/Lf.kt"
            crlf_file = root / "mod/src/test/kotlin/Crlf.kt"
            lf_file.parent.mkdir(parents=True, exist_ok=True)
            crlf_file.parent.mkdir(parents=True, exist_ok=True)
            lf_file.write_bytes(b"package a\nclass Lf\n")
            crlf_file.write_bytes(b"package a\r\nclass Crlf\r\n")

            self.assertEqual(SPDX.main(["--fix", str(root)]), 0)
            self.assertEqual(
                lf_file.read_bytes(),
                b"// SPDX-License-Identifier: Apache-2.0\npackage a\nclass Lf\n",
            )
            self.assertEqual(
                crlf_file.read_bytes(),
                b"// SPDX-License-Identifier: Apache-2.0\r\npackage a\r\nclass Crlf\r\n",
            )
            self.assertEqual(SPDX.main([str(root)]), 0)


if __name__ == "__main__":
    unittest.main()
