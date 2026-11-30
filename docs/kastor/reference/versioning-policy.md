# Versioning Policy

{% include version-banner.md %}

> **Authoritative policy for 0.x:** the [compatibility policy](../../reference/release-contract.md#compatibility-policy) in the release contract. While Kastor is in 0.x, breaking changes bump the **minor** version, not the major version; where this page differs, the release contract applies.

## Overview

Kastor RDF SDK follows [Semantic Versioning (Semver)](https://semver.org/) to ensure predictable versioning and clear communication about API changes. This document outlines our versioning strategy, backward compatibility guarantees, and deprecation policies.

## Semantic Versioning

Kastor uses the `MAJOR.MINOR.PATCH` version format following [Semantic Versioning 2.0.0](https://semver.org/):

- **Pre-`1.0.0` (`0.x`, including current `0.3.0-SNAPSHOT`)**:
  - **MINOR (`0.X.0`)**: New features **and** breaking changes (every breaking change bumps at least the minor version, e.g., `0.3.x` → `0.4.0`).
  - **PATCH (`0.X.Y`)**: Backward-compatible bug fixes and security fixes only.
- **From `1.0.0` onward**:
  - **MAJOR (`X.0.0`)**: Breaking changes that require consumer code changes or recompilation.
  - **MINOR (`X.Y.0`)**: Backward-compatible features and enhancements.
  - **PATCH (`X.Y.Z`)**: Backward-compatible bug fixes.

### Version Format

```
<MAJOR>.<MINOR>.<PATCH>[-<PRERELEASE>][+<BUILD>]
```

Examples:
- `0.3.0-SNAPSHOT` - Active pre-`1.0.0` development snapshot
- `0.3.0` - Pre-`1.0.0` minor release
- `0.3.1` - Patch release with compatible bug fixes
- `1.0.0-rc.1` - Release candidate for the first stable major release
- `1.0.0` - First stable major release

## Backward Compatibility & ABI Verification

### Compatibility Commitments (`0.3.0-SNAPSHOT` → `1.0.0`)

- **During `0.x` (current `0.3.0-SNAPSHOT` through pre-`1.0.0`)**: Binary and source compatibility are guaranteed within a `0.MINOR.x` patch line. Breaking changes may land in a new `0.MINOR.0` release and are documented under *Breaking changes* in [`CHANGELOG.md`](https://github.com/geoknoesis/kastor/blob/main/CHANGELOG.md) with migration steps.
- **At and after `1.0.0`**: Full SemVer backward compatibility (source, binary, and documented behaviour) is guaranteed within the same `MAJOR` version:
  - ✅ **Public API methods & signatures** remain stable (names, parameter types, return types)
  - ✅ **Public data classes & sealed hierarchies** preserve binary and source compatibility
  - ✅ **Public interfaces & constants** preserve their contracts

### Binary Compatibility Checks (`.api` Baselines & Explicit API)

Kastor enforces ABI stability mechanically on every pull request and push to `main`:

- **Checked-in `.api` dumps (`<module>/api/*.api`)**: All **25** published JVM modules maintain checked-in Kotlin binary-compatibility baselines validated by Kotlin's Gradle `abiValidation {}` (`checkKotlinAbi`, wired into `./gradlew check`).
- **Reviewed baseline updates**: Changing a public ABI requires an explicit `./gradlew updateKotlinAbi` run reviewed in the pull request.
- **Automated compatibility diffing**: `scripts/compare-api-dumps.py` rejects removed declarations, altered signatures, and new abstract members on public interfaces or classes between two `.api` dumps; pure additions are compatible.
- **Explicit API visibility**: All published Kotlin library modules enforce explicit visibility and return types (`-Xexplicit-api=strict`) and treat compiler warnings as errors (`-Werror`).

### What Constitutes a Breaking Change?

A breaking change bumps at least **MINOR** in `0.x` and **MAJOR** from `1.0.0` onward:

1. **Source-incompatible changes**: Removing or renaming a public declaration, changing parameter or return types, adding an abstract member to a consumer-implemented interface/class, adding a subtype to a sealed hierarchy matched exhaustively, or changing a default argument's meaning.
2. **Binary-incompatible changes**: Any removal or alteration of an existing entry in a module's `<module>/api/*.api` dump.
3. **Behaviourally incompatible changes**: Changes to documented contracts in the [release contract](../../reference/release-contract.md), KDoc, serialized RDF output, generated code names/shapes, default option values, exception types, or resource-ownership/threading semantics.
4. **Platform-incompatible changes**: Raising the minimum JDK or Kotlin version, or upgrading a major version of a third-party library exposed in Kastor's public API (Jena, RDF4J, OWL API).

### What Does NOT Require a Breaking Bump?

These changes are allowed in compatible **MINOR** (from `1.0.0`) or **PATCH** releases:

- ✅ **New APIs**: Pure additions to `.api` baselines (new classes, methods, or non-breaking overloads)
- ✅ **Deprecated APIs**: Marking APIs with `@Deprecated(level = WARNING)` and a `ReplaceWith` migration hint
- ✅ **Internal Changes**: Implementation or `internal` changes that leave `.api` dumps and documented contracts intact
- ✅ **Bug Fixes**: Correcting behaviour that contradicted its documentation (called out in `CHANGELOG.md` if callers may have relied on the buggy behaviour)
- ✅ **Performance Improvements**: Optimizations that preserve contracts

## Deprecation Strategy

### Deprecation Process

When an API needs to be removed or replaced, we follow this process:

1. **Mark as Deprecated**: Use Kotlin's `@Deprecated(level = DeprecationLevel.WARNING)` with a `ReplaceWith` hint wherever possible
2. **Document in `CHANGELOG.md`**: Announce the deprecation and replacement path
3. **Grace Period**:
   - **In `0.x`**: Keep for at least **one minor release** at `WARNING` before moving to `ERROR` and then removal (security and correctness fixes may break immediately when explicitly noted in `CHANGELOG.md`)
   - **From `1.0.0` onward**: Keep deprecated APIs until the next **MAJOR** release before removal

### Deprecation Example

```kotlin
@Deprecated(
    message = "Use Rdf.memory() instead",
    replaceWith = ReplaceWith("Rdf.memory()", "com.geoknoesis.kastor.rdf.Rdf"),
    level = DeprecationLevel.WARNING
)
fun createMemoryRepository(): RdfRepository {
    return Rdf.memory()
}
```

### Deprecation Levels

- **WARNING**: API is deprecated but still functional (default)
- **ERROR**: API is deprecated and will cause compilation errors
- **HIDDEN**: API is hidden from IDE autocomplete (rarely used)

## Version Compatibility

### Kotlin Version Compatibility

| Kastor Version | Minimum Kotlin | Recommended Kotlin | Notes |
|----------------|----------------|-------------------|-------|
| 0.1.x          | 1.9+           | 2.3.x             | Initial release (historical) |
| 0.3.x          | 2.4            | 2.4.21            | Current (`0.3.0-SNAPSHOT`), KSP `2.3.13` |
| 1.0.x          | 2.4+           | 2.4.21+           | Planned stable release |

### Java Version Compatibility

| Kastor Version | Minimum Java | Recommended Java | Notes |
|----------------|--------------|------------------|-------|
| 0.1.x          | 17+          | 17+              | JVM target: 17 (historical) |
| 0.3.x          | 21+          | 21+              | JVM target: 21 (current, `0.3.0-SNAPSHOT`) |
| 1.0.x          | 21+          | 21+              | JVM target: 21 (planned) |

### Provider Compatibility

All published Kastor modules share the single Kastor version from root `gradle.properties` (aligned via `kastor-bom`, except the two build-time modules and optional LGPL `rdf-reasoning-hermit`), while integrating with pinned backend libraries:

| Provider Artifact | Backend Library | Compatibility |
|-------------------|-----------------|---------------|
| `rdf-jena` (`:rdf:jena`) | Apache Jena 6.2.0 | Built and tested against Jena 6.2.0 (with Apache Thrift 0.25.0) |
| `rdf-rdf4j` (`:rdf:rdf4j`) | Eclipse RDF4J 5.3.2 | Built and tested against RDF4J 5.3.2 (JDK 21 compatible) |
| `rdf-sparql` (`:rdf:sparql`) | HTTP/SPARQL 1.1 Protocol | JDK 21 `java.net.http.HttpClient`; compatible with SPARQL 1.1 endpoints |
| `rdf-reasoning-hermit` (`:rdf:reasoning-hermit`) | OWL API 5.5.1 + HermiT 1.4.5.519 | Optional LGPL-carrying opt-in provider; excluded from `kastor-bom` |

## Generated Code Stability

### Code Generation Determinism

Kastor Gen guarantees **deterministic code generation**:

- ✅ **Same Input → Same Output**: Identical SHACL shapes and JSON-LD contexts produce identical generated code
- ✅ **Stable API**: Generated interfaces and classes maintain stable structure across regenerations
- ✅ **Reproducible Builds**: Code generation is deterministic and reproducible

### Generated Code Versioning

Generated code follows these principles:

1. **No Breaking Changes in MINOR/PATCH**: Generated code structure remains stable
2. **New Features in MINOR**: New generation features added without breaking existing code
3. **Breaking Changes in MAJOR**: Structural changes to generated code require MAJOR version bump

### Ontology Evolution

When your ontology (SHACL shapes or JSON-LD context) changes:

- **New Properties**: Added without breaking existing code
- **Removed Properties**: May cause compilation errors (requires code update)
- **Renamed Properties**: Treated as removal + addition (requires code update)
- **Type Changes**: May cause compilation errors (requires code update)

**Best Practice**: Version your ontologies and regenerate code when ontology changes.

## Migration Guides

### Upgrading Between Versions

When upgrading Kastor versions:

1. **Check Release Notes**: Review breaking changes and new features
2. **Update Dependencies**: Update version in `build.gradle.kts` or `pom.xml`
3. **Fix Deprecation Warnings**: Address any deprecated API usage
4. **Run Tests**: Ensure all tests pass with new version
5. **Review Generated Code**: Regenerate code if using Kastor Gen

### Example: Upgrading to a new release (replace `X.Y.Z`)

```kotlin
// build.gradle.kts (prefer the BOM — see docs/kastor/getting-started/installation.md)
dependencies {
    implementation(platform("com.geoknoesis.kastor:kastor-bom:X.Y.Z"))
    implementation("com.geoknoesis.kastor:rdf-core")
    implementation("com.geoknoesis.kastor:rdf-jena")
}
```

**Note**: Minor and patch releases should be drop-in replacements. If you encounter issues, check the release notes for breaking changes.

### Example: Upgrading from 0.x to 1.0.0

When upgrading to 1.0.0 (when released):

1. **Review Breaking Changes**: Check migration guide for 1.0.0
2. **Update Deprecated APIs**: Replace deprecated APIs with new ones
3. **Update Code**: Make necessary code changes for breaking changes
4. **Test Thoroughly**: Run comprehensive tests

## Version Support Policy

### Supported Versions

- **Current Version**: Latest stable release (actively maintained)
- **Previous MAJOR Version**: Supported for security fixes only (6 months)
- **Older Versions**: Not supported (no updates or fixes)

### Support Timeline

| Version Line | Status | Notes |
|--------------|--------|-------|
| `0.1.x` / `0.2.x` | Superseded | Historical pre-release development lines |
| `0.3.x` (`0.3.0-SNAPSHOT`) | Active development | Unpublished snapshot; pre-`1.0.0` API hardening |
| `1.0.x` | Planned | First stable release under full SemVer major-version guarantees |

**Note**: Support timelines are subject to change. Check release notes for specific support periods.

## Pre-Release Versions

### Release Candidates

Release candidates (RC) are pre-release versions for testing:

- Format: `X.Y.Z-rc.N` (e.g., `1.0.0-rc.1`)
- **Not recommended for production**
- May contain bugs or incomplete features
- API may change before final release

### Snapshots

Snapshot versions are development builds:

- Format: `X.Y.Z-SNAPSHOT`
- **Not recommended for production**
- May be unstable or broken
- API may change at any time

## Versioning Best Practices

### For Library Developers

1. **Follow Semver**: Use MAJOR.MINOR.PATCH format
2. **Document Breaking Changes**: Clearly document in release notes
3. **Deprecate Before Removing**: Give users time to migrate
4. **Maintain Changelog**: Keep detailed changelog of changes
5. **Tag Releases**: Tag releases in version control

### For Library Users

1. **Pin Versions**: Use specific versions in production (avoid `+` ranges)
2. **Test Upgrades**: Test upgrades in development before production
3. **Monitor Deprecations**: Address deprecation warnings promptly
4. **Read Release Notes**: Review release notes before upgrading
5. **Report Issues**: Report compatibility issues or bugs

## Changelog and Release Notes

### Changelog Format

Release notes follow this format:

```markdown
## [Version] - YYYY-MM-DD

### Added
- New features

### Changed
- Changes to existing features

### Deprecated
- Deprecated APIs

### Removed
- Removed APIs

### Fixed
- Bug fixes

### Security
- Security fixes
```

### Accessing Release Notes

- **GitHub Releases**: Check GitHub releases page
- **Changelog File**: See `CHANGELOG.md` in repository
- **Documentation**: See version-specific documentation

## Questions and Support

If you have questions about versioning:

1. **Check Documentation**: Review this document and related guides
2. **Check Release Notes**: Review release notes for your version
3. **Open an Issue**: Report versioning concerns or questions
4. **Contact Maintainers**: Reach out to maintainers for clarification

## Related Documentation

- [Installation Guide](../getting-started/installation.md) - How to install and configure Kastor
- [Compatibility Matrix](compatibility.md) - Detailed compatibility information
- [Migration guides](../guides/migrating-to-rdf-1.2.md) - RDF 1.2 migration notes
- [API Reference](../api/api-reference.md) - Complete API documentation

