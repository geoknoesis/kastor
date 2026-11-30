import importlib.util
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("check-doc-versions.py")
spec = importlib.util.spec_from_file_location("check_doc_versions", SCRIPT)
docs = importlib.util.module_from_spec(spec)
spec.loader.exec_module(docs)


class CheckDocVersionsTest(unittest.TestCase):
    def test_stale_banner_version_and_jdk_are_reported(self):
        text = "> **Version**: Kastor RDF SDK `0.2.0` · Kotlin `2.x` · Java `17+`\n".replace("\n", "\n")
        problems = docs.check_text("docs/_includes/version-banner.md", text, "0.3.0-SNAPSHOT", "21")
        self.assertEqual(len(problems), 2)
        self.assertIn("0.2.0", problems[0])
        self.assertIn("toolchain is 21", problems[1])

    def test_current_banner_passes(self):
        text = "> **Version**: Kastor RDF SDK `0.3.0-SNAPSHOT` · Java `21+`\n"
        self.assertEqual(docs.check_text("docs/_includes/version-banner.md", text, "0.3.0-SNAPSHOT", "21"), [])

    def test_prose_mention_is_reported(self):
        for text in ("Kastor 0.2.0 targets RDF 1.2", "Kastor **0.2.0** targets", "> **Kastor 0.2.0 update.**"):
            self.assertEqual(len(docs.check_text("docs/a.md", text, "0.3.0-SNAPSHOT", "21")), 1, text)

    def test_historical_phrasing_and_placeholders_pass(self):
        text = "Kastor (since 0.2.0) implements RDF 1.2\n" 'implementation(platform("com.geoknoesis.kastor:kastor-bom:X.Y.Z"))\n'
        self.assertEqual(docs.check_text("docs/a.md", text, "0.3.0-SNAPSHOT", "21"), [])

    def test_jdk_only_checked_in_includes(self):
        self.assertEqual(docs.check_text("docs/a.md", "needs Java 17+", "0.3.0-SNAPSHOT", "21"), [])

    def test_the_scan_applies_the_banner_jdk_check_and_covers_root_documents(self):
        # Round 12: main() re-implemented the coordinate loop without the JDK check, so a stale banner passed.
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            (root / "docs/_includes").mkdir(parents=True)
            (root / "docs/_includes/version-banner.md").write_text("Kastor RDF SDK `0.3.0` · Java `17+`\n", encoding="utf-8")
            (root / "README.md").write_text("ok\n", encoding="utf-8")
            (root / "CONTRIBUTING.md").write_text("Kastor 0.2.0 is current\n", encoding="utf-8")
            (root / "CHANGELOG.md").write_text("Kastor 0.1.0 history\n", encoding="utf-8")
            problems = docs.scan(root, "0.3.0", "21")
        self.assertEqual(2, len(problems), problems)
        self.assertTrue(any("toolchain is 21" in p for p in problems))
        self.assertTrue(any(p.startswith("CONTRIBUTING.md:1") for p in problems))

    def test_module_readmes_are_checked_and_build_outputs_are_ignored(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            (root / "rdf/provider").mkdir(parents=True)
            (root / "build").mkdir()
            (root / "rdf/provider/README.md").write_text("com.geoknoesis.kastor:rdf-core:0.2.0")
            (root / "build/README.md").write_text("com.geoknoesis.kastor:rdf-core:0.1.0")
            problems = docs.scan(root, "0.3.0-SNAPSHOT", "21")
        self.assertEqual(1, len(problems))
        self.assertIn("rdf/provider/README.md", problems[0])

    def test_versioning_policy_is_no_longer_exempt(self):
        self.assertNotIn("docs/kastor/reference/versioning-policy.md", docs.HISTORICAL)

    def test_dead_sonatype_ossrh_urls_are_rejected_in_docs_and_readme(self):
        for rel in ("README.md", "docs/kastor/getting-started/installation.md"):
            for url in (
                "https://oss.sonatype.org/content/repositories/snapshots",
                "https://s01.oss.sonatype.org/content/repositories/snapshots",
            ):
                with self.subTest(rel=rel, url=url):
                    problems = docs.check_text(rel, f"maven {{ url = uri(\"{url}\") }}\n", "0.3.0-SNAPSHOT", "21")
                    self.assertEqual(1, len(problems), problems)
                    self.assertIn("dead Sonatype OSSRH URL", problems[0])
        self.assertEqual(
            docs.check_text("docs/a.md", "https://central.sonatype.com/repository/maven-snapshots/\n", "0.3.0-SNAPSHOT", "21"),
            [],
        )


if __name__ == "__main__":
    unittest.main()
