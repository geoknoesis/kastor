# Documentation review and verification

Reviewed **2026-11-19** against this source checkout. Final assessed score:
**9.9/10 for the documented JVM development profile**. This is a review judgment,
not a measured defect probability, release certification or claim that every
fragment compiles as a standalone application.

## Rubric and review iterations

| Dimension | Weight | Awarded | Evidence |
|---|---:|---:|---|
| API and capability accuracy | 30 | 30 | Source checks of term types, provider support, transactions, graph ownership, validation and generated wrappers. |
| Installation and task completion | 25 | 24.5 | Exact quickstart built and ran in an independent composite consumer; source substitutions and unpublished artifact status documented. |
| Examples and limitations | 25 | 24.5 | Nine selected Markdown fixtures compile and execute; current Kotlin fences received a syntax review; application fragments and API signatures have explicit context. |
| Navigation and rendering | 10 | 10 | Source links, explicit heading anchors, navigation and the locally built Jekyll site pass offline checks. |
| Maintenance and ownership | 10 | 10 | Version checks, link-checker regression tests, extracted examples and rendered-site checks are wired into repository verification/CI. |
| **Total** | **100** | **99** | **9.9/10** |

The first pass corrected broken source links, stale type references, misleading
platform/publication claims and unsupported productivity percentages. The next
pass checked rendered HTML, fixed source-only links that broke after publication,
and compiled the actual quickstart and provider examples. The final pass corrected
Kotlin syntax, read-only handle mutation, stale wrapper assumptions, transaction
scope and installation substitutions, then repeated the checks.

No confirmed material documentation defect remained in that reviewed profile.
The remaining point reflects incomplete exhaustive semantic compilation of all
fragments and the limits of offline verification. Historical reviews, changelogs
and design proposals retain their historical/proposed status; they are not a
current support contract. See the [release contract](release-contract.md).

## Reproduce the checks

From the repository root with Python 3.10+, JDK 21 and the Gradle wrapper:

```bash
./gradlew verifyQualityGates :examples:hello-world:verifyDocumentationExamples
```

On Windows use `.\gradlew.bat`. The quality gate runs the Python tool tests,
documented-version check, source-link check and the existing repository gates.
Example selections live in
[the owning example module's manifest](https://github.com/geoknoesis/kastor/blob/main/examples/hello-world/documentation-examples.json).
The extractor reads the Markdown itself; there is no independently maintained
copy of the selected example bodies. Fixtures supply declared imports/context
where a page intentionally presents a fragment.

The nine executable fixtures cover the complete quickstart, RDF4J named graphs,
graph-only memory, explicit registry, datasets, transactions, the README Jena
bridge, vocabulary lookup and validated side-channel writing. The last fixture
uses an application validator to verify call order and rollback; it is not a
substitute for the SHACL adapters' own tests.

Build the site using the repository's [local preview instructions](../README.md),
then check the generated output, for example:

```bash
python scripts/check-doc-links.py --rendered build/documentation-review/site --baseurl /kastor
```

The Pages workflow checks the rendered HTML before uploading an artifact and
does not deploy pull-request builds. Local checks do not establish that a hosted
workflow has run or that a future deployment succeeded.

## Example conventions and verification limits

- A **complete application** includes its setup and entry point. Other examples
  may require the page's imports, repository, generated domain classes or inputs.
- API signature inventories and architecture sketches are descriptive, not
  complete implementation files. Deliberately invalid examples explain the
  failure they illustrate.
- Syntax review does not resolve symbols or type-check every fragment. Only
  manifest-selected fixtures and the independent consumer were compiled/executed
  as part of this documentation review.
- Local links and self-repository source targets are checked offline. External
  sites, credentials, registry availability and remote services are not live CI
  dependencies. Standard status is pinned to dated primary sources in the
  release contract.

Plugin instructions and review evidence belong to their owning modules in the
separate plugins repository. This page covers Kastor documentation and its
shared verification infrastructure.
