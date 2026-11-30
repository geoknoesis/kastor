"""Regression checks for Kastor's staged JVM publication contract."""
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
VCS_URL = "https://github.com/geoknoesis/kastor"
POM = '''<project xmlns="http://maven.apache.org/POM/4.0.0">
<groupId>example</groupId><artifactId>library</artifactId><version>1</version>
<name>Library</name><description>A library</description><url>https://example.org</url>
<licenses><license><name>Apache 2</name><url>https://example.org/license</url></license></licenses>
<scm><url>https://example.org/source</url><connection>scm:git:https://example.org/source.git</connection>
<developerConnection>scm:git:ssh://git@example.org/source.git</developerConnection></scm>
<issueManagement><system>Issues</system><url>https://example.org/issues</url></issueManagement>
<developers><developer><id>dev</id><name>Developer</name><url>https://example.org/dev</url></developer></developers>
{packaging}</project>'''


class StagedPublicationGate(unittest.TestCase):
    def setUp(self):
        scratch = ROOT / "build/review/publication-gate-checks"
        scratch.mkdir(parents=True, exist_ok=True)
        self.temp = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.pom = self.directory / "library-1.pom"
        self.pom.write_text(POM.format(packaging=""), encoding="utf-8")
        self.jar("", "com/example/Library.class", b"bytecode")
        self.jar("-sources", "Library.kt", b"class Library")
        self.jar("-javadoc", "index.html", b"<html>Library</html>")
        self.sbom("example", "library")

    def sbom(self, group, artifact, *, vcs_url=VCS_URL, license_id="Apache-2.0",
             components=None, dependencies=None, purl_override=None, stem="library-1"):
        purl = purl_override or f"pkg:maven/{group}/{artifact}@1"
        root_comp = {
            "type": "library",
            "bom-ref": purl,
            "group": group,
            "name": artifact,
            "version": "1",
            "purl": purl,
            "licenses": [{"license": {"id": license_id}}] if license_id else [],
            "externalReferences": [{"type": "vcs", "url": vcs_url}] if vcs_url else [],
        }
        doc = {
            "bomFormat": "CycloneDX",
            "specVersion": "1.6",
            "metadata": {"component": root_comp},
            "components": components or [],
            "dependencies": dependencies or [],
        }
        (self.directory / f"{stem}-cyclonedx.json").write_text(json.dumps(doc), encoding="utf-8")

        def xml_comp(c, include_ext=False):
            lic_xml = ""
            if c.get("licenses"):
                items = "".join(
                    f"<license><id>{item['license']['id']}</id></license>"
                    for item in c["licenses"]
                )
                lic_xml = f"<licenses>{items}</licenses>"
            ext_xml = ""
            if include_ext and c.get("externalReferences"):
                refs = "".join(
                    f'<reference type="{r["type"]}"><url>{r["url"]}</url></reference>'
                    for r in c["externalReferences"]
                )
                ext_xml = f"<externalReferences>{refs}</externalReferences>"
            return (
                f'<component type="library" bom-ref="{c.get("bom-ref", c.get("purl", ""))}">'
                f'<group>{c.get("group", "")}</group><name>{c.get("name", "")}</name>'
                f'<version>{c.get("version", "1")}</version>{lic_xml}'
                f'<purl>{c.get("purl", "")}</purl>{ext_xml}</component>'
            )

        comps_xml = "".join(xml_comp(c) for c in (components or []))
        deps_xml = ""
        for d in (dependencies or []):
            nested = "".join(f'<dependency ref="{t}"/>' for t in d.get("dependsOn", []))
            deps_xml += f'<dependency ref="{d["ref"]}">{nested}</dependency>'
        (self.directory / f"{stem}-cyclonedx.xml").write_text(
            '<bom xmlns="http://cyclonedx.org/schema/bom/1.6">'
            f'<metadata>{xml_comp(root_comp, include_ext=True)}</metadata>'
            f'<components>{comps_xml}</components>'
            f'<dependencies>{deps_xml}</dependencies></bom>',
            encoding="utf-8",
        )

    def jar(self, classifier, name, content, *, stem="library-1", include_legal=True, extra_entries=None):
        with ZipFile(self.directory / f"{stem}{classifier}.jar", "w") as archive:
            archive.writestr(name, content)
            if include_legal:
                archive.writestr("META-INF/LICENSE", b"Apache License 2.0\n")
                archive.writestr("META-INF/NOTICE", b"Kastor Notice\n")
            for k, v in (extra_entries or {}).items():
                archive.writestr(k, v)

    def gate(self, *extra_args):
        return subprocess.run(
            [sys.executable, str(ROOT / "scripts/check-staged-publications.py"),
             str(self.directory), *extra_args],
            capture_output=True, text=True,
        )

    def test_complete_library_passes(self):
        result = self.gate()
        self.assertEqual(0, result.returncode, result.stderr)

    def test_missing_meta_inf_license_or_notice_fails(self):
        for classifier, name in (("", "com/example/Library.class"), ("-sources", "Library.kt"), ("-javadoc", "index.html")):
            for missing in ("META-INF/LICENSE", "META-INF/NOTICE"):
                with self.subTest(classifier=classifier, missing=missing):
                    keep = {"META-INF/LICENSE": b"Apache", "META-INF/NOTICE": b"Notice"}
                    del keep[missing]
                    self.jar(classifier, name, b"content", include_legal=False, extra_entries=keep)
                    result = self.gate()
                    self.assertNotEqual(0, result.returncode)
                    self.assertIn(missing, result.stdout + result.stderr)
                    self.jar(classifier, name, b"content")

    def test_special_module_notices_are_required(self):
        for artifact, notice_entry in (
            ("rdf-holon", "META-INF/W3C-SHACL-NOTICE"),
            ("rdf-reasoning-hermit", "META-INF/LGPL-DEPENDENCIES-NOTICE"),
        ):
            with self.subTest(artifact=artifact):
                self.bom(artifact, group="com.geoknoesis.kastor")
                self.sbom("com.geoknoesis.kastor", artifact)
                self.pom.write_text(
                    POM.format(packaging="")
                    .replace("<groupId>example</groupId>", "<groupId>com.geoknoesis.kastor</groupId>")
                    .replace("<artifactId>library</artifactId>", f"<artifactId>{artifact}</artifactId>"),
                    encoding="utf-8",
                )
                self.jar("", "com/geoknoesis/kastor/A.class", b"bytecode")
                result = self.gate()
                self.assertNotEqual(0, result.returncode)
                self.assertIn(notice_entry, result.stdout + result.stderr)

                self.jar("", "com/geoknoesis/kastor/A.class", b"bytecode", extra_entries={notice_entry: b"Notice"})
                result = self.gate()
                self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_sbom_rejects_project_path_vcs_undeclared_and_raw_names(self):
        self.bom("rdf-core", group="com.geoknoesis.kastor")
        self.pom.write_text(
            POM.format(packaging="")
            .replace("<groupId>example</groupId>", "<groupId>com.geoknoesis.kastor</groupId>")
            .replace("<artifactId>library</artifactId>", "<artifactId>rdf-core</artifactId>"),
            encoding="utf-8",
        )
        # project_path PURL
        self.sbom(
            "com.geoknoesis.kastor", "rdf-core",
            purl_override="pkg:maven/com.geoknoesis.kastor/rdf-core@1?project_path=%3Ardf%3Acore",
        )
        self.assertNotEqual(0, self.gate().returncode)

        # Wrong VCS URL
        self.sbom("com.geoknoesis.kastor", "rdf-core", vcs_url="ssh://git@github.com:geoknoesis/kastor.git")
        self.assertNotEqual(0, self.gate().returncode)

        # UNDECLARED license
        self.sbom("com.geoknoesis.kastor", "rdf-core", license_id="UNDECLARED")
        self.assertNotEqual(0, self.gate().returncode)

        # Raw Gradle subproject name in components
        self.sbom(
            "com.geoknoesis.kastor", "rdf-core",
            components=[{
                "group": "com.geoknoesis.kastor",
                "name": "jena",
                "version": "1",
                "purl": "pkg:maven/com.geoknoesis.kastor/jena@1",
                "licenses": [{"license": {"id": "Apache-2.0"}}],
            }],
        )
        self.assertNotEqual(0, self.gate().returncode)

        # Valid normalized component passes
        self.sbom(
            "com.geoknoesis.kastor", "rdf-core",
            components=[{
                "group": "com.geoknoesis.kastor",
                "name": "rdf-sparql-contract",
                "version": "1",
                "purl": "pkg:maven/com.geoknoesis.kastor/rdf-sparql-contract@1",
                "licenses": [{"license": {"id": "Apache-2.0"}}],
            }],
            dependencies=[{
                "ref": "pkg:maven/com.geoknoesis.kastor/rdf-core@1",
                "dependsOn": ["pkg:maven/com.geoknoesis.kastor/rdf-sparql-contract@1"],
            }],
        )
        result = self.gate()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_split_packages_flag_detects_overlapping_packages(self):
        # Add a second publication sharing com.example
        other_pom = self.directory / "other-1.pom"
        other_pom.write_text(
            POM.format(packaging="").replace("<artifactId>library</artifactId>", "<artifactId>other</artifactId>"),
            encoding="utf-8",
        )
        self.jar("", "com/example/Other.class", b"bytecode", stem="other-1")
        self.jar("-sources", "Other.kt", b"class Other", stem="other-1")
        self.jar("-javadoc", "index.html", b"<html>Other</html>", stem="other-1")
        self.sbom("example", "other", stem="other-1")

        # By default, split packages fail on com.example
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("com.example", result.stdout + result.stderr)
        # Explicit opt-out passes
        self.assertEqual(0, self.gate("--no-check-split-packages").returncode)

        # Move second jar to distinct package -> passes by default
        self.jar("", "com/other/Other.class", b"bytecode", stem="other-1")
        result = self.gate()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_dependency_without_version_fails(self):
        self.pom.write_text(POM.format(packaging="<dependencies><dependency><groupId>at.yawk.lz4</groupId>"
                                                 "<artifactId>lz4-java</artifactId><scope>runtime</scope>"
                                                 "</dependency></dependencies>"), encoding="utf-8")
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("at.yawk.lz4:lz4-java", result.stdout + result.stderr)

    def test_module_dependency_without_version_fails(self):
        (self.directory / "library-1.module").write_text(json.dumps({"variants": [{"name": "runtimeElements",
            "dependencies": [{"group": "at.yawk.lz4", "module": "lz4-java"}]}]}), encoding="utf-8")
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("at.yawk.lz4:lz4-java", result.stdout + result.stderr)

    def test_module_dependency_with_version_passes(self):
        (self.directory / "library-1.module").write_text(json.dumps({"variants": [{"name": "runtimeElements",
            "dependencies": [{"group": "g", "module": "m", "version": {"requires": "1.0"}}]}]}), encoding="utf-8")
        result = self.gate()
        self.assertEqual(0, result.returncode, result.stderr)

    def test_pom_only_publication_does_not_require_jars(self):
        self.pom.write_text(POM.format(packaging="<packaging>pom</packaging>"), encoding="utf-8")
        for jar in self.directory.glob("*.jar"):
            jar.unlink()
        self.assertEqual(0, self.gate().returncode)

    def test_missing_main_binary_fails(self):
        (self.directory / "library-1.jar").unlink()
        self.assertNotEqual(0, self.gate().returncode)

    def test_empty_metadata_fails(self):
        for tag, value in (("name", "Library"), ("groupId", "example"), ("id", "dev")):
            with self.subTest(tag=tag):
                self.pom.write_text(POM.format(packaging="").replace(
                    f"<{tag}>{value}</{tag}>", f"<{tag}> </{tag}>"), encoding="utf-8")
                self.assertNotEqual(0, self.gate().returncode)

    def test_empty_license_container_fails(self):
        start = POM.index("<licenses>")
        end = POM.index("</licenses>") + len("</licenses>")
        self.pom.write_text((POM[:start] + "<licenses/>" + POM[end:]).format(packaging=""), encoding="utf-8")
        self.assertNotEqual(0, self.gate().returncode)

    def test_empty_archive_entries_fail(self):
        for classifier, name in (("", "Library.class"), ("-sources", "Library.kt"),
                                 ("-javadoc", "index.html")):
            with self.subTest(classifier=classifier):
                self.jar(classifier, name, b"")
                self.assertNotEqual(0, self.gate().returncode)
                self.jar(classifier, name, b"content")

    def test_kastor_artifact_ids_follow_naming_scheme(self):
        for artifact, ok in (("rdf-sparql-lang", True), ("kastor-gen-runtime", True), ("onto-quality", True),
                             ("kastor-bom", True), ("sparql-lang", False), ("gradle-plugin", False)):
            with self.subTest(artifact=artifact):
                self.bom(artifact, group="com.geoknoesis.kastor")
                self.sbom("com.geoknoesis.kastor", artifact)
                self.pom.write_text(POM.format(packaging="").replace("<groupId>example</groupId>", "<groupId>com.geoknoesis.kastor</groupId>")
                                    .replace("<artifactId>library</artifactId>", f"<artifactId>{artifact}</artifactId>"), encoding="utf-8")
                self.assertEqual(ok, self.gate().returncode == 0)

    def test_missing_sbom_fails(self):
        for extension in ("json", "xml"):
            with self.subTest(extension=extension):
                (self.directory / f"library-1-cyclonedx.{extension}").unlink()
                self.assertNotEqual(0, self.gate().returncode)
                self.sbom("example", "library")

    def test_sbom_for_another_artifact_fails(self):
        self.sbom("example", "other")
        self.assertNotEqual(0, self.gate().returncode)

    def test_malformed_sbom_fails(self):
        for extension in ("json", "xml"):
            with self.subTest(extension=extension):
                (self.directory / f"library-1-cyclonedx.{extension}").write_text("{<", encoding="utf-8")
                self.assertNotEqual(0, self.gate().returncode)
                self.sbom("example", "library")

    def test_missing_release_pom_links_fail(self):
        for element in ("<developerConnection>scm:git:ssh://git@example.org/source.git</developerConnection>",
                        "<url>https://example.org/issues</url>", "<url>https://example.org/dev</url>"):
            with self.subTest(element=element):
                self.pom.write_text(POM.format(packaging="").replace(element, ""), encoding="utf-8")
                self.assertNotEqual(0, self.gate().returncode)

    def bom(self, *members, group="example"):
        managed = "".join(f"<dependency><groupId>{group}</groupId><artifactId>{member}</artifactId>"
                          "<version>1</version></dependency>" for member in members)
        bom = self.directory / "bom" / "kastor-bom-1.pom"
        bom.parent.mkdir(exist_ok=True)
        bom.write_text(POM.format(packaging="<packaging>pom</packaging><dependencyManagement><dependencies>"
                                            f"{managed}</dependencies></dependencyManagement>")
                       .replace("<artifactId>library</artifactId>", "<artifactId>kastor-bom</artifactId>")
                       .replace("<groupId>example</groupId>", f"<groupId>{group}</groupId>", 1),
                       encoding="utf-8")

    def test_bom_whose_members_are_all_staged_passes(self):
        self.bom("library")
        result = self.gate()
        self.assertEqual(0, result.returncode, result.stderr)

    def test_bom_member_that_was_not_staged_fails(self):
        self.bom("library", "rdf-holon")
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("example:rdf-holon", result.stdout + result.stderr)

    def test_kastor_publications_without_a_staged_bom_fail(self):
        # Round 12: without a staged kastor-bom the BOM-member check had nothing to compare and passed.
        self.sbom("com.geoknoesis.kastor", "rdf-core")
        self.pom.write_text(POM.format(packaging="").replace("<groupId>example</groupId>", "<groupId>com.geoknoesis.kastor</groupId>")
                            .replace("<artifactId>library</artifactId>", "<artifactId>rdf-core</artifactId>"), encoding="utf-8")
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("kastor-bom", result.stdout + result.stderr)
        self.bom("rdf-core", group="com.geoknoesis.kastor")
        result = self.gate()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_sbom_rejects_bsd_4_clause_license_on_any_component(self):
        # JSON + XML third-party component with BSD-4-Clause must fail
        self.sbom(
            "example", "library",
            components=[{
                "group": "dk.brics.automaton",
                "name": "automaton",
                "version": "1.11-8",
                "purl": "pkg:maven/dk.brics.automaton/automaton@1.11-8",
                "licenses": [{"license": {"id": "BSD-4-Clause"}}],
            }],
        )
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("BSD-4-Clause", result.stdout + result.stderr)

        # Normalized to BSD-2-Clause passes
        self.sbom(
            "example", "library",
            components=[{
                "group": "dk.brics.automaton",
                "name": "automaton",
                "version": "1.11-8",
                "purl": "pkg:maven/dk.brics.automaton/automaton@1.11-8",
                "licenses": [{"license": {"id": "BSD-2-Clause"}}],
            }],
        )
        result = self.gate()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

        # XML-only BSD-4-Clause must also fail
        xml_path = self.directory / "library-1-cyclonedx.xml"
        xml_path.write_text(
            xml_path.read_text(encoding="utf-8").replace("BSD-2-Clause", "BSD-4-Clause"),
            encoding="utf-8",
        )
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("BSD-4-Clause", result.stdout + result.stderr)

    def test_non_snapshot_release_rejects_snapshot_dependencies(self):
        # 1. POM dependency with -SNAPSHOT
        self.pom.write_text(
            POM.format(
                packaging="<dependencies><dependency><groupId>org.example</groupId>"
                          "<artifactId>dep</artifactId><version>1.0.0-SNAPSHOT</version>"
                          "</dependency></dependencies>"
            ),
            encoding="utf-8",
        )
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("-SNAPSHOT", result.stdout + result.stderr)
        self.pom.write_text(POM.format(packaging=""), encoding="utf-8")

        # 2. .module dependency with -SNAPSHOT
        module_path = self.directory / "library-1.module"
        module_path.write_text(
            json.dumps({
                "variants": [{
                    "name": "runtimeElements",
                    "dependencies": [{"group": "org.example", "module": "dep", "version": {"requires": "1.0.0-SNAPSHOT"}}],
                }]
            }),
            encoding="utf-8",
        )
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("-SNAPSHOT", result.stdout + result.stderr)
        module_path.unlink()

        # 3. CycloneDX JSON + XML SBOM component with -SNAPSHOT
        self.sbom(
            "example", "library",
            components=[{
                "group": "org.example",
                "name": "dep",
                "version": "1.0.0-SNAPSHOT",
                "purl": "pkg:maven/org.example/dep@1.0.0-SNAPSHOT",
                "licenses": [{"license": {"id": "Apache-2.0"}}],
            }],
        )
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("-SNAPSHOT", result.stdout + result.stderr)

        # 4. XML-only SBOM dependency ref with -SNAPSHOT
        self.sbom("example", "library")
        xml_path = self.directory / "library-1-cyclonedx.xml"
        xml_path.write_text(
            xml_path.read_text(encoding="utf-8").replace(
                "<dependencies></dependencies>",
                '<dependencies><dependency ref="pkg:maven/example/library@1">'
                '<dependency ref="pkg:maven/org.example/dep@1.0.0-SNAPSHOT"/></dependency></dependencies>',
            ),
            encoding="utf-8",
        )
        result = self.gate()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("-SNAPSHOT", result.stdout + result.stderr)

    def test_snapshot_release_allows_snapshot_dependencies(self):
        self.pom.write_text(
            POM.format(
                packaging="<dependencies><dependency><groupId>org.example</groupId>"
                          "<artifactId>dep</artifactId><version>1.0.0-SNAPSHOT</version>"
                          "</dependency></dependencies>"
            ).replace("<version>1</version>", "<version>1.0.0-SNAPSHOT</version>"),
            encoding="utf-8",
        )
        (self.directory / "library-1.module").write_text(
            json.dumps({
                "variants": [{
                    "name": "runtimeElements",
                    "dependencies": [{"group": "org.example", "module": "dep", "version": {"requires": "1.0.0-SNAPSHOT"}}],
                }]
            }),
            encoding="utf-8",
        )
        self.sbom(
            "example", "library",
            purl_override="pkg:maven/example/library@1.0.0-SNAPSHOT",
            components=[{
                "group": "org.example",
                "name": "dep",
                "version": "1.0.0-SNAPSHOT",
                "purl": "pkg:maven/org.example/dep@1.0.0-SNAPSHOT",
                "licenses": [{"license": {"id": "Apache-2.0"}}],
            }],
        )
        result = self.gate()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_invalid_zip_fails(self):
        (self.directory / "library-1.jar").write_bytes(b"not a zip")
        self.assertNotEqual(0, self.gate().returncode)


if __name__ == "__main__":
    unittest.main()
