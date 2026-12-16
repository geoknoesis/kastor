"""Validate staged POM metadata, legal notices, source/documentation jars, CycloneDX SBOMs, and split packages."""
import argparse
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile

MAVEN_NS = {"m": "http://maven.apache.org/POM/4.0.0"}
KASTOR_GROUP = "com.geoknoesis.kastor"
GENERIC_FALLBACK_DESCRIPTION = "Kastor Kotlin RDF and ontology tools"
EXPECTED_VCS_URL = "https://github.com/geoknoesis/kastor"
# Artifact naming scheme for the com.geoknoesis.kastor group (plugin markers use their own group).
ARTIFACT_ID = re.compile(r"rdf-[a-z0-9-]+|kastor-bom|kastor-[a-z0-9-]+-starter|kastor-gen-[a-z0-9-]+|onto-quality(-[a-z0-9-]+)?")
KASTOR_PURL_ARTIFACT = re.compile(r"^pkg:maven/com\.geoknoesis\.kastor/([^@?]+)@")


def _require_jar_entry(archive: ZipFile, jar: Path, entry_name: str) -> None:
    try:
        info = archive.getinfo(entry_name)
    except KeyError:
        raise SystemExit(f"Missing {entry_name} in {jar}")
    if info.is_dir() or info.file_size <= 0:
        raise SystemExit(f"Empty {entry_name} in {jar}")


def _is_snapshot_version(value: str) -> bool:
    return value.strip().endswith("-SNAPSHOT")


def _is_snapshot_ref(ref: str) -> bool:
    if "@" not in ref:
        return False
    version_part = ref.rsplit("@", 1)[1].split("?", 1)[0].strip()
    return version_part.endswith("-SNAPSHOT")


def _check_forbidden_licenses(sbom_path: Path, comp_group: str, comp_name: str, values: list[str]) -> None:
    if any("BSD-4-CLAUSE" in v.upper() for v in values):
        raise SystemExit(f"{sbom_path}: forbidden BSD-4-Clause license on {comp_group}:{comp_name}")


def _check_kastor_ref(sbom_path: Path, ref: str, label: str, *, is_release: bool = False) -> None:
    if "?project_path=" in ref or "&project_path=" in ref:
        raise SystemExit(f"{sbom_path}: {label} still contains project_path query: {ref}")
    if is_release and _is_snapshot_ref(ref):
        raise SystemExit(f"{sbom_path}: non-SNAPSHOT release {label} references -SNAPSHOT version: {ref}")
    match = KASTOR_PURL_ARTIFACT.match(ref)
    if match:
        artifact_name = match.group(1)
        if not ARTIFACT_ID.fullmatch(artifact_name):
            raise SystemExit(
                f"{sbom_path}: {label} uses non-published Kastor artifact name '{artifact_name}': {ref}"
            )


def _check_json_component(sbom_path: Path, comp: dict, is_root: bool, *, is_release: bool = False) -> None:
    comp_group = str(comp.get("group", "")).strip()
    comp_name = str(comp.get("name", "")).strip()
    comp_version = str(comp.get("version", "")).strip()
    comp_purl = str(comp.get("purl", "")).strip()
    comp_ref = str(comp.get("bom-ref", "")).strip()
    if is_release and _is_snapshot_version(comp_version):
        raise SystemExit(
            f"{sbom_path}: non-SNAPSHOT release component {comp_group}:{comp_name} has -SNAPSHOT version '{comp_version}'"
        )
    for label, value in (("purl", comp_purl), ("bom-ref", comp_ref)):
        if value:
            _check_kastor_ref(sbom_path, value, f"component {label}", is_release=is_release)

    licenses = comp.get("licenses")
    all_license_values: list[str] = []
    if isinstance(licenses, list):
        for entry in licenses:
            if not isinstance(entry, dict):
                continue
            expression = str(entry.get("expression", "")).strip()
            lic = entry.get("license") or {}
            lic_id = str(lic.get("id", "")).strip() if isinstance(lic, dict) else ""
            lic_name = str(lic.get("name", "")).strip() if isinstance(lic, dict) else ""
            all_license_values.extend(v for v in (expression, lic_id, lic_name) if v)
    _check_forbidden_licenses(sbom_path, comp_group, comp_name, all_license_values)

    if comp_group == KASTOR_GROUP:
        if not ARTIFACT_ID.fullmatch(comp_name):
            raise SystemExit(f"{sbom_path}: component name '{comp_name}' is not a published Kastor artifactId")
        if comp_purl and not comp_purl.startswith(f"pkg:maven/{KASTOR_GROUP}/{comp_name}@"):
            raise SystemExit(f"{sbom_path}: component purl '{comp_purl}' does not match artifactId '{comp_name}'")
        if not isinstance(licenses, list) or not licenses:
            raise SystemExit(f"{sbom_path}: missing license on {KASTOR_GROUP}:{comp_name}")
        for entry in licenses:
            if not isinstance(entry, dict):
                raise SystemExit(f"{sbom_path}: invalid license entry on {KASTOR_GROUP}:{comp_name}")
            expression = str(entry.get("expression", "")).strip()
            lic = entry.get("license") or {}
            lic_id = str(lic.get("id", "")).strip() if isinstance(lic, dict) else ""
            lic_name = str(lic.get("name", "")).strip() if isinstance(lic, dict) else ""
            values = [v for v in (expression, lic_id, lic_name) if v]
            if not values:
                raise SystemExit(f"{sbom_path}: empty license on {KASTOR_GROUP}:{comp_name}")
            if any(v.upper() == "UNDECLARED" for v in values):
                raise SystemExit(f"{sbom_path}: UNDECLARED license on {KASTOR_GROUP}:{comp_name}")

    if is_root:
        ext_refs = comp.get("externalReferences") or []
        vcs_urls = [
            str(ref.get("url", "")).strip()
            for ref in ext_refs
            if isinstance(ref, dict) and str(ref.get("type", "")).strip() == "vcs"
        ]
        if EXPECTED_VCS_URL not in vcs_urls:
            raise SystemExit(
                f"{sbom_path}: metadata.component missing VCS URL {EXPECTED_VCS_URL} (found: {vcs_urls})"
            )


def _validate_json_sbom(json_sbom: Path, expected_purl_prefix: str, *, is_release: bool = False) -> None:
    try:
        document = json.loads(json_sbom.read_text(encoding="utf-8"))
        component = document["metadata"]["component"]
    except (ValueError, KeyError, TypeError) as error:
        raise SystemExit(f"Invalid CycloneDX JSON {json_sbom}: {error}")
    if document.get("bomFormat") != "CycloneDX" or not str(component.get("purl", "")).startswith(expected_purl_prefix):
        raise SystemExit(f"{json_sbom}: not a CycloneDX SBOM for {expected_purl_prefix}")
    _check_json_component(json_sbom, component, is_root=True, is_release=is_release)
    for comp in document.get("components") or []:
        if isinstance(comp, dict):
            _check_json_component(json_sbom, comp, is_root=False, is_release=is_release)
    for dep in document.get("dependencies") or []:
        if not isinstance(dep, dict):
            continue
        dep_ref = str(dep.get("ref", "")).strip()
        if dep_ref:
            _check_kastor_ref(json_sbom, dep_ref, "dependencies.ref", is_release=is_release)
        for target in dep.get("dependsOn") or []:
            _check_kastor_ref(json_sbom, str(target).strip(), "dependencies.dependsOn", is_release=is_release)


def _check_xml_component(sbom_path: Path, comp: ET.Element, c_ns: dict, is_root: bool, *, is_release: bool = False) -> None:
    comp_group = comp.findtext("c:group", "", c_ns).strip()
    comp_name = comp.findtext("c:name", "", c_ns).strip()
    comp_version = comp.findtext("c:version", "", c_ns).strip()
    comp_purl = comp.findtext("c:purl", "", c_ns).strip()
    comp_ref = comp.get("bom-ref", "").strip()
    if is_release and _is_snapshot_version(comp_version):
        raise SystemExit(
            f"{sbom_path}: non-SNAPSHOT release component {comp_group}:{comp_name} has -SNAPSHOT version '{comp_version}'"
        )
    for label, value in (("purl", comp_purl), ("bom-ref", comp_ref)):
        if value:
            _check_kastor_ref(sbom_path, value, f"component {label}", is_release=is_release)

    licenses_el = comp.find("c:licenses", c_ns)
    license_values = []
    if licenses_el is not None:
        for lic in licenses_el.findall("c:license", c_ns):
            lic_id = lic.findtext("c:id", "", c_ns).strip()
            lic_name = lic.findtext("c:name", "", c_ns).strip()
            if lic_id:
                license_values.append(lic_id)
            if lic_name:
                license_values.append(lic_name)
        for expr in licenses_el.findall("c:expression", c_ns):
            text = (expr.text or "").strip()
            if text:
                license_values.append(text)
    _check_forbidden_licenses(sbom_path, comp_group, comp_name, license_values)

    if comp_group == KASTOR_GROUP:
        if not ARTIFACT_ID.fullmatch(comp_name):
            raise SystemExit(f"{sbom_path}: component name '{comp_name}' is not a published Kastor artifactId")
        if comp_purl and not comp_purl.startswith(f"pkg:maven/{KASTOR_GROUP}/{comp_name}@"):
            raise SystemExit(f"{sbom_path}: component purl '{comp_purl}' does not match artifactId '{comp_name}'")
        if licenses_el is None:
            raise SystemExit(f"{sbom_path}: missing license on {KASTOR_GROUP}:{comp_name}")
        if not license_values:
            raise SystemExit(f"{sbom_path}: empty license on {KASTOR_GROUP}:{comp_name}")
        if any(v.upper() == "UNDECLARED" for v in license_values):
            raise SystemExit(f"{sbom_path}: UNDECLARED license on {KASTOR_GROUP}:{comp_name}")

    if is_root:
        vcs_urls = [
            ref.findtext("c:url", "", c_ns).strip()
            for ref in comp.findall("c:externalReferences/c:reference", c_ns)
            if ref.get("type", "").strip() == "vcs"
        ]
        if EXPECTED_VCS_URL not in vcs_urls:
            raise SystemExit(
                f"{sbom_path}: metadata/component missing VCS URL {EXPECTED_VCS_URL} (found: {vcs_urls})"
            )


def _validate_xml_sbom(xml_sbom: Path, expected_purl_prefix: str, *, is_release: bool = False) -> None:
    try:
        sbom_root = ET.parse(xml_sbom).getroot()
    except ET.ParseError as error:
        raise SystemExit(f"Invalid CycloneDX XML {xml_sbom}: {error}")
    xml_ns = sbom_root.tag[1:].split("}")[0] if sbom_root.tag.startswith("{") else ""
    c_ns = {"c": xml_ns}
    root_comp = sbom_root.find("c:metadata/c:component", c_ns)
    xml_purl = root_comp.findtext("c:purl", "", c_ns).strip() if root_comp is not None else ""
    if not xml_ns.startswith("http://cyclonedx.org/schema/bom/") or not xml_purl.startswith(expected_purl_prefix):
        raise SystemExit(f"{xml_sbom}: not a CycloneDX SBOM for {expected_purl_prefix}")
    _check_xml_component(xml_sbom, root_comp, c_ns, is_root=True, is_release=is_release)
    for comp in sbom_root.findall("c:components/c:component", c_ns):
        _check_xml_component(xml_sbom, comp, c_ns, is_root=False, is_release=is_release)
    for dep in sbom_root.findall("c:dependencies/c:dependency", c_ns):
        dep_ref = dep.get("ref", "").strip()
        if dep_ref:
            _check_kastor_ref(xml_sbom, dep_ref, "dependencies/dependency/@ref", is_release=is_release)
        for nested in dep.findall("c:dependency", c_ns):
            nested_ref = nested.get("ref", "").strip()
            if nested_ref:
                _check_kastor_ref(xml_sbom, nested_ref, "dependencies/dependency/dependency/@ref", is_release=is_release)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository", nargs="?", type=Path, default=Path("build/release-repository"))
    parser.add_argument(
        "--check-split-packages",
        action=argparse.BooleanOptionalAction,
        default=True,
        help="Fail if any non-empty Java/Kotlin .class package appears in multiple staged binary JARs (default: enabled).",
    )
    args = parser.parse_args(argv)
    repository = args.repository
    poms = sorted(repository.rglob("*.pom"))
    if not poms:
        raise SystemExit("No staged publications found")

    package_owners: dict[str, set[str]] = {}
    for pom in poms:
        root = ET.parse(pom).getroot()
        for field in (
            "groupId", "artifactId", "version", "name", "description", "url",
            "licenses/license/name", "licenses/license/url", "scm/url", "scm/connection",
            "scm/developerConnection", "issueManagement/url",
            "developers/developer/id", "developers/developer/name", "developers/developer/url",
        ):
            query = "/".join(f"m:{part}" for part in field.split("/"))
            if not root.findtext(query, "", MAVEN_NS).strip():
                raise SystemExit(f"{pom}: missing or empty {field}")
        description_text = root.findtext("m:description", "", MAVEN_NS).strip()
        if description_text == GENERIC_FALLBACK_DESCRIPTION:
            raise SystemExit(f"{pom}: POM uses generic fallback description '{GENERIC_FALLBACK_DESCRIPTION}'; provide a module-specific description")
        group = root.findtext("m:groupId", "", MAVEN_NS).strip()
        artifact = root.findtext("m:artifactId", "", MAVEN_NS).strip()
        pom_version = root.findtext("m:version", "", MAVEN_NS).strip()
        is_release = not _is_snapshot_version(pom_version)
        if group == KASTOR_GROUP and not ARTIFACT_ID.fullmatch(artifact):
            raise SystemExit(
                f"{pom}: artifactId breaks the naming scheme "
                "(rdf-*, kastor-bom, kastor-gen-*, onto-quality[-*])"
            )
        # Every dependency must carry a version for consumers: a version supplied only by the internal build platform
        # is lost on publication and makes the artifact unresolvable outside this build.
        for dependency in root.findall("m:dependencies/m:dependency", MAVEN_NS):
            dep_version = dependency.findtext("m:version", "", MAVEN_NS).strip()
            coordinates = (
                f"{dependency.findtext('m:groupId', '', MAVEN_NS)}:"
                f"{dependency.findtext('m:artifactId', '', MAVEN_NS)}"
            )
            if not dep_version:
                raise SystemExit(f"{pom}: dependency {coordinates} has no version")
            if is_release and _is_snapshot_version(dep_version):
                raise SystemExit(
                    f"{pom}: non-SNAPSHOT release dependency {coordinates} has -SNAPSHOT version '{dep_version}'"
                )
        if is_release:
            for dependency in root.findall("m:dependencyManagement/m:dependencies/m:dependency", MAVEN_NS):
                dep_version = dependency.findtext("m:version", "", MAVEN_NS).strip()
                if dep_version and _is_snapshot_version(dep_version):
                    coordinates = (
                        f"{dependency.findtext('m:groupId', '', MAVEN_NS)}:"
                        f"{dependency.findtext('m:artifactId', '', MAVEN_NS)}"
                    )
                    raise SystemExit(
                        f"{pom}: non-SNAPSHOT release managed dependency {coordinates} has -SNAPSHOT version '{dep_version}'"
                    )
        module = pom.with_suffix(".module")
        if module.is_file():
            for variant in json.loads(module.read_text(encoding="utf-8")).get("variants", []):
                for dependency in variant.get("dependencies", []):
                    version = dependency.get("version") or {}
                    version_values = [str(version.get(key)).strip() for key in ("requires", "strictly", "prefers") if version.get(key)]
                    if not version_values:
                        raise SystemExit(
                            f"{module}: dependency {dependency.get('group')}:{dependency.get('module')} "
                            f"has no version in variant {variant.get('name')}"
                        )
                    if is_release and any(_is_snapshot_version(v) for v in version_values):
                        raise SystemExit(
                            f"{module}: non-SNAPSHOT release dependency {dependency.get('group')}:{dependency.get('module')} "
                            f"has -SNAPSHOT version in variant {variant.get('name')}"
                        )
                if is_release:
                    for constraint in variant.get("dependencyConstraints", []):
                        version = constraint.get("version") or {}
                        version_values = [str(version.get(key)).strip() for key in ("requires", "strictly", "prefers") if version.get(key)]
                        if any(_is_snapshot_version(v) for v in version_values):
                            raise SystemExit(
                                f"{module}: non-SNAPSHOT release dependencyConstraint {constraint.get('group')}:{constraint.get('module')} "
                                f"has -SNAPSHOT version in variant {variant.get('name')}"
                            )
        if root.findtext("m:packaging", "jar", MAVEN_NS) == "pom":
            continue
        for classifier in ("binary", "sources", "javadoc"):
            jar = pom.with_name(pom.stem + ("" if classifier == "binary" else f"-{classifier}") + ".jar")
            if not jar.is_file():
                raise SystemExit(f"Missing {jar}")
            with ZipFile(jar) as archive:
                suffix = {"binary": ".class", "javadoc": ".html", "sources": ".kt"}[classifier]
                if not any(
                    not entry.is_dir() and entry.filename.endswith(suffix) and entry.file_size > 0
                    for entry in archive.infolist()
                ):
                    raise SystemExit(f"Empty {classifier} content in {jar}")
                if archive.testzip() is not None:
                    raise SystemExit(f"Corrupt {classifier} content in {jar}")
                _require_jar_entry(archive, jar, "META-INF/LICENSE")
                _require_jar_entry(archive, jar, "META-INF/NOTICE")
                if classifier == "binary" and group == KASTOR_GROUP:
                    if artifact == "rdf-holon":
                        _require_jar_entry(archive, jar, "META-INF/W3C-SHACL-NOTICE")
                    elif artifact == "rdf-reasoning-hermit":
                        _require_jar_entry(archive, jar, "META-INF/LGPL-DEPENDENCIES-NOTICE")
                if classifier == "binary" and args.check_split_packages:
                    for entry in archive.infolist():
                        if entry.is_dir() or not entry.filename.endswith(".class"):
                            continue
                        if entry.filename.startswith("META-INF/") or "/" not in entry.filename:
                            continue
                        basename = entry.filename.rsplit("/", 1)[1]
                        if basename in ("module-info.class", "package-info.class"):
                            continue
                        pkg = entry.filename.rsplit("/", 1)[0].replace("/", ".")
                        package_owners.setdefault(pkg, set()).add(jar.name)

        # CycloneDX SBOM of the module's runtime closure, in both encodings, describing this artifact.
        purl_prefix = f"pkg:maven/{group}/{artifact}@"
        json_sbom, xml_sbom = (pom.with_name(pom.stem + f"-cyclonedx.{ext}") for ext in ("json", "xml"))
        for sbom in (json_sbom, xml_sbom):
            if not sbom.is_file():
                raise SystemExit(f"Missing SBOM {sbom}")
        _validate_json_sbom(json_sbom, purl_prefix, is_release=is_release)
        _validate_xml_sbom(xml_sbom, purl_prefix, is_release=is_release)

    if args.check_split_packages:
        splits = {pkg: sorted(jars) for pkg, jars in sorted(package_owners.items()) if len(jars) > 1}
        if splits:
            details = "\n  ".join(f"{pkg}: {', '.join(jars)}" for pkg, jars in splits.items())
            raise SystemExit(f"Split packages detected across staged binary JARs:\n  {details}")

    # Every module the BOM manages must be staged, so a new publication (for example rdf-holon) cannot reach a release
    # without passing the checks above and the consumer builds that resolve through the BOM.
    staged = {
        (root.findtext("m:groupId", "", MAVEN_NS).strip(), root.findtext("m:artifactId", "", MAVEN_NS).strip())
        for root in (ET.parse(pom).getroot() for pom in poms)
    }
    # Without a staged BOM the member check below has nothing to compare against and would pass vacuously.
    if any(group == KASTOR_GROUP for group, _ in staged) and (KASTOR_GROUP, "kastor-bom") not in staged:
        raise SystemExit("Kastor publications were staged without com.geoknoesis.kastor:kastor-bom")
    for pom in poms:
        root = ET.parse(pom).getroot()
        if root.findtext("m:artifactId", "", MAVEN_NS).strip() != "kastor-bom":
            continue
        group = root.findtext("m:groupId", "", MAVEN_NS).strip()
        for dependency in root.findall("m:dependencyManagement/m:dependencies/m:dependency", MAVEN_NS):
            coordinates = (
                dependency.findtext("m:groupId", "", MAVEN_NS).strip(),
                dependency.findtext("m:artifactId", "", MAVEN_NS).strip(),
            )
            if coordinates[0] == group and coordinates not in staged:
                raise SystemExit(f"{pom}: BOM member {':'.join(coordinates)} was not staged")
    print(f"Validated metadata, legal notices, required artifacts and SBOMs for {len(poms)} staged publications")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
