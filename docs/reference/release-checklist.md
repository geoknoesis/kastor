# Release checklist

This is the exact procedure for the first release from the hardened build. `release-readiness.yml` runs weekly on `main` and on manual dispatch, but not on every push: a green run on an older commit says nothing about the release commit. `main` CI must be green on the release commit, including the quality gates that `check` runs. `publish.yml` has never run (nothing is published yet). Every step below must run for real before a tag is pushed. Local runs do not replace them.

Expected runtimes: CI about 20 minutes on Windows (Linux is shorter); release readiness about 60–90 minutes per OS plus 25–40 minutes for the signing job; publish about 20 minutes plus Central Portal validation (up to 30 minutes).

## Status of repository settings

The settings below are applied. They were last read back with read-only `gh api` calls on 2026-10-26; re-check each row with the commands in step 3.5 before relying on it. Two items are still open: the Dependency graph (optional) and the four environment secrets, which only a maintainer can enter.

| Setting | Current state | Required by | Step |
|---|---|---|---|
| Dependency graph | **disabled** (`GET repos/geoknoesis/kastor/dependency-graph/sbom` returns 404) | GitHub dependency review in `dependency-review.yml` (skipped with a notice while disabled; `dependency-review` is therefore not a required check) | 3.1 (optional) |
| `release` environment and its reviewers | **live**: required reviewers, deployments only from `v*` tags | `publish.yml` approval gate | 3.3 |
| `release-tags` tag ruleset | **active** (24258018): only admins may create, update or delete `v*` tags | only admins may push `v*` tags | 3.3 |
| `main-protection` branch ruleset | **active** (24258020): pull requests (0 approvals), no force-push or deletion, admin bypass in `pull_request` mode only. The disabled "My ruleset" (16510997) is still there and unused | PRs, no force-push or deletion on `main` | 3.3 |
| `main-required-checks` branch ruleset | **active** (25840953), strict, no bypass actors. Required checks: `build (ubuntu-latest)`, `build (windows-latest)`, `shacl-w3c-suite`, `macos` | required checks that nobody, including admins, can bypass | 3.3 |
| Pages source | **workflow** (`build_type: workflow`) | `pages.yml` as the only deployment | 3.3 |
| Code security | **enabled**: Dependabot vulnerability alerts, Dependabot security updates, secret scanning and push protection | leaked-secret blocking, dependency fixes | 3.3 |
| Private vulnerability reporting | **enabled** (`{"enabled":true}`) | `SECURITY.md` reporting channel | 3.3 |
| Environment secrets (6) | **not set** (`gh api repos/geoknoesis/kastor/environments/release/secrets` lists none) | `publish.yml` signing, Maven Central Portal upload, and Gradle Plugin Portal upload (`GRADLE_PUBLISH_KEY`, `GRADLE_PUBLISH_SECRET`) | 3.4 |

`scripts/check-release-checklist.py` (run by the gate-script unit tests) fails when the test floors quoted in step 2 differ from those `release-readiness.yml` enforces. The table above is not generated: it records the live state, so re-read it when settings change.

## 1. Land the changes through a pull request

1. Push the branch: `git push -u origin <branch>`.
2. Open a pull request to `main`. Wait for these checks to go green:
   - `build (ubuntu-latest)`, `build (windows-latest)`: `check` (including the quality gates), conformance smoke, `buildHealth` and reviewed dependency advice, executed-test floor, module floors and skip allowlist; on pull requests the Linux job also compares the complexity baseline with the base branch's. `buildHealth` itself only reports advice; the next step fails on any advice that `scripts/dependency-advice-exceptions.json` does not review.
   - `macos`: the same `check` and test gates on macOS (it does not run `buildHealth`).
   - `shacl-w3c-suite`: the pinned W3C SHACL 1.2 corpus (the required suite must execute all 166 cases).
   - `dependency-review`: OSV lockfile audit and secret scan; GitHub dependency review runs only when the Dependency graph is enabled, otherwise the step is skipped with a notice.
3. Fix failures in the PR. Do not lower floors or add allowlist entries without a reason.
4. Merge.

## 2. Run release readiness manually on `main`

1. Start it and follow the run:

   ```bash
   gh workflow run release-readiness.yml --ref main
   gh run list --workflow release-readiness.yml --limit 1          # note the run id
   gh run watch <run-id> --exit-status
   ```

2. Verify in the run:
   - `staged-consumer (ubuntu-latest)` and `staged-consumer (windows-latest)` both pass, then `local-signing` passes.
   - The *Verify executed test counts and skips* step prints the counts above the floors (overall 5,800; RDF corpus 1,845; SHACL module 460 with `Shacl12NativeConformanceTest=166`).
   - The *Inspect metadata and documentation jars* step prints `Validated metadata, required artifacts and SBOMs for N staged publications`. Confirm `scripts/check-staged-publications.py` verified:
     - every binary, sources, and javadoc JAR bundles `META-INF/LICENSE` and `META-INF/NOTICE` (and `rdf-reasoning-hermit` carries `META-INF/LGPL-DEPENDENCIES-NOTICE` and LGPL POM comments while remaining excluded from `kastor-bom`);
     - every published JVM module has normalized CycloneDX SBOMs (`*-cyclonedx.json` and `*-cyclonedx.xml`) using published Maven `artifactId` coordinates (`pkg:maven/com.geoknoesis.kastor/<artifactId>@<version>`) rather than internal Gradle project directory names.
   - The *Verify plugin configuration cache reuse* step passes (`Reusing configuration cache`).
3. Download and inspect the artifacts (`gh run download <run-id>`):
   - `staged-release-ubuntu-latest` / `staged-release-windows-latest`: `release-repository/` holds every expected artifact ID (`rdf-*`, `kastor-gen-*`, `onto-quality*`, `kastor-bom`, the plugin marker `com.geoknoesis.kastor.gen.gradle.plugin`), unsigned, and each JVM module's normalized `-cyclonedx.json`/`-cyclonedx.xml` SBOM. **This exact artifact is what `publish.yml` signs and uploads for a tag.**
   - `local-signing-evidence`: `signing-verification.json` lists the verified artifacts (including detached `.asc` signatures on every JAR, POM, `.module`, and `-cyclonedx.{json,xml}` SBOM) with `"tampered_artifact_rejected": true`. Only a run on the release commit counts.
4. Run **Conformance** manually (`gh workflow run conformance.yml --ref main`) and check that the full RDF 1.2 and SHACL 1.2 floors pass.

## 3. Configure GitHub (once, maintainer with admin rights)

The settings are already applied (see the status table). Re-running the script is safe: it changes only what differs and warns before removing a required check.

Run these in this order.

1. **(Optional) enable the Dependency graph:** Settings → Code security → Dependency graph → Enable. Verify with `gh api repos/geoknoesis/kastor/dependency-graph/sbom --jq .sbom.name` (prints a name instead of `404`). With it enabled, `dependency-review` runs GitHub's dependency review and the configure script makes it a required check. Without it, the check still runs the OSV audit and secret scan but is not required.
2. **Dry run** (sends only read-only GET requests) and read the printed *Plan*:

   ```bash
   scripts/configure-github-release.sh --reviewer <your-github-login>
   ```

   Check that the plan shows:
   - required checks `build (ubuntu-latest)`, `build (windows-latest)`, `shacl-w3c-suite`, plus `macos` (unless `--no-macos`) and `dependency-review` only if the graph is enabled, in the ruleset `main-required-checks`, which has no bypass actors;
   - `bypass: repository admins (RepositoryRole 5, pull_request mode)` on `main-protection`: an admin may merge their own PR without an approval, but never pushes to `main` directly and never merges past a red or pending required check. Pass `--no-admin-bypass` to require approvals from admins too;
   - `Pages build type: legacy -> workflow`;
   - the *Code security* block with the current state of each setting (settings already enabled are skipped).

   Flags: `--require-dependency-review` forces the check to be required, and `--no-dependency-review` never requires it. `macos` is required by default (it runs on every PR); `--no-macos` drops it, and the dry run then prints a WARNING that applying removes it. The script keeps every currently required check it does not manage; a "WARNING: applying REMOVES" line in the dry run means a check would disappear. `--approvals N` requires N approving reviews (default 0).
3. **Apply:**

   ```bash
   scripts/configure-github-release.sh --reviewer <your-github-login> --apply
   ```

   It creates or updates:
   - the `release` environment with required reviewers and deployments only from `v*` tags;
   - the `release-tags` tag ruleset: only admins may create, update or delete `v*` tags;
   - the `main-protection` branch ruleset: pull requests, no force-push or deletion, admin bypass of the PR rule in `pull_request` mode;
   - the `main-required-checks` branch ruleset: the strict required checks above, with no bypass actors;
   - GitHub Pages built by GitHub Actions (`pages.yml`) instead of the legacy branch build;
   - code security: Dependabot vulnerability alerts (`PUT vulnerability-alerts`), Dependabot security updates (`PUT automated-security-fixes`), secret scanning with push protection (`PATCH` `security_and_analysis`), and private vulnerability reporting (`PUT private-vulnerability-reporting`). Pass `--no-security-features` to leave these untouched. Private repositories must enable the Dependency graph first (step 1).
4. **Secrets.** Set the release environment secrets (Maven Central Portal + signing, plus Gradle Plugin Portal credentials for `com.geoknoesis.kastor.gen`). Values are entered interactively, never as arguments:

   ```bash
   gh secret set KASTOR_SIGNING_KEY      --env release < private-key.asc
   gh secret set KASTOR_SIGNING_PASSWORD --env release
   gh secret set CENTRAL_TOKEN_USERNAME  --env release
   gh secret set CENTRAL_TOKEN_PASSWORD  --env release
   gh secret set GRADLE_PUBLISH_KEY      --env release
   gh secret set GRADLE_PUBLISH_SECRET   --env release
   gh secret list --env release
   ```

5. **Verify:**
   - `gh api repos/geoknoesis/kastor/environments/release`;
   - `gh api repos/geoknoesis/kastor/rulesets`: `main-protection`, `main-required-checks` and `release-tags` are `active`, and `gh api repos/geoknoesis/kastor/rulesets/<main-required-checks id> --jq .bypass_actors` prints `[]`;
   - `gh api repos/geoknoesis/kastor/pages --jq .build_type` must print `workflow`;
   - `gh api repos/geoknoesis/kastor --jq .security_and_analysis` shows `secret_scanning` and `secret_scanning_push_protection` `enabled`, and `gh api repos/geoknoesis/kastor/private-vulnerability-reporting` prints `{"enabled":true}`.

   Push to `main` once. Only **Deploy documentation to GitHub Pages** should deploy; the legacy *pages build and deployment* run should no longer appear.

## 4. Tag and publish

1. Release commit (through a PR): `version=X.Y.Z` in `gradle.properties` and the dated `CHANGELOG.md` section. Tags always have the `v` prefix; the historical `0.2.1` tag predates this convention and is not reused.
2. After merge: `git tag -s vX.Y.Z <merge-commit> && git push origin vX.Y.Z`.
3. **Publish release** runs release readiness in the same workflow run, then waits for approval on the `release` environment. Approve it.
4. The publish job then runs these steps in order:
   - It fails fast on blank secrets.
   - It refuses a version already on Maven Central.
   - It refuses to upload while an earlier deployment of the same tag is still live (see below).
   - It does **not** rebuild. It downloads the `staged-release-ubuntu-latest` artifact that readiness staged, tested and consumed in this run, and verifies its checksums and metadata.
   - It signs every published file with the release key and verifies each detached `.asc` signature (including every `.jar`, `.pom`, `.module`, `*-cyclonedx.json`, and `*-cyclonedx.xml` SBOM), then zips the bundle. The bundle's SHA-256 is written to the job summary.
   - It records a GitHub build provenance attestation (`actions/attest-build-provenance`) for every jar, POM, Gradle module file, CycloneDX SBOM and the bundle. Check one with `gh attestation verify <file> --repo geoknoesis/kastor`.
   - It uploads the bundle to Maven Central Portal (`https://central.sonatype.com/api/v1/publisher`) and records the deployment id as the artifact `central-deployment-vX.Y.Z` (kept 90 days).
   - It polls the Central Portal. It fails with the portal's error details if validation fails, and succeeds at `VALIDATED`.
   - Automated Gradle Plugin Portal publication: verify the `:kastor-gen:gradle-plugin:publishPlugins` step publishes `com.geoknoesis.kastor.gen` (`X.Y.Z`) to <https://plugins.gradle.org/plugin/com.geoknoesis.kastor.gen> using `GRADLE_PUBLISH_KEY` / `GRADLE_PUBLISH_SECRET`.
5. Release the validated deployment at <https://central.sonatype.com/publishing/deployments> (replaces retired OSSRH) and confirm `com.geoknoesis.kastor.gen` is visible on the Gradle Plugin Portal.
6. Bump `main` to the next `-SNAPSHOT`.

### Re-running a tag and dropping a deployment

The Central Portal Publisher API has no endpoint to list deployments or find one by name. `GET /api/v1/publisher/published` only reports components that are already `PUBLISHED`. Before uploading, `publish.yml` therefore queries the status of every deployment id recorded in `central-deployment-<tag>` artifacts. Any recorded deployment that is `PENDING`, `VALIDATING`, `VALIDATED`, `PUBLISHING` or `PUBLISHED` blocks the upload. `FAILED` or dropped (404) deployments do not.

To re-upload a tag whose deployment is still `VALIDATED` (for example after a wrong approval):

1. Find the id: the *Upload bundle* step log or job summary, or the `central-deployment-vX.Y.Z` artifact.
2. Drop it: <https://central.sonatype.com/publishing/deployments> → the deployment → **Drop**. The API equivalent is `curl -X DELETE -H "Authorization: Bearer <base64 user:token>" https://central.sonatype.com/api/v1/publisher/deployment/<id>`; only `VALIDATED` or `FAILED` deployments can be dropped.
3. Re-run the failed publish job.

A deployment already `PUBLISHING` or `PUBLISHED` cannot be dropped: release a new version.

One gap remains. If the runner dies between the upload's HTTP response and the record step, no id is recorded. Check the portal for a `kastor-X.Y.Z` deployment before re-running a job that died in *Upload bundle*.

## If something fails

| Symptom | Action |
|---|---|
| `Blank or missing secrets in the 'release' environment` | Set the secrets (step 3.4); re-run the job. |
| `already published on Maven Central` | Versions are immutable. Release a new version. |
| `already has live Central Portal deployments` | Release it in the portal, or drop it (see above) and re-run. |
| `staged-release-ubuntu-latest has no release-repository` / checksum mismatch | Readiness did not stage in this run; re-run the whole workflow, not only the publish job. |
| Central deployment `FAILED` | Read the printed errors, drop the deployment in the portal, fix, and release a new patch version if the tag cannot be reused. |
| `Required suite missing, too small or skipped` | The W3C corpus was not fetched or the harness fell back to the bundled fixture. Check `scripts/fetch-conformance-data.py` output. |
| Dependabot Gradle PR fails on locks or verification metadata | Run `scripts/refresh-dependency-locks.sh --commit` on the PR branch (see CONTRIBUTING). |
| `Dependency review skipped: the Dependency graph is not enabled` notice | Expected until step 3.1; not a failure. |

## Known limitations

- **Dependency verification is checksum-only.** `gradle/verification-metadata.xml` sets `verify-signatures` to `false` on purpose: SHA-256 checksums of every resolved artifact are pinned and reviewed, but PGP signatures of upstream artifacts are not checked, so a first-seen artifact is trusted on the checksum recorded when the metadata is regenerated (`scripts/regenerate-verification-metadata.sh`). Enabling signature verification is a possible future hardening, not a current guarantee.
- **Build-script conventions deferred on purpose.** The root `build.gradle.kts` adds shared test dependencies (`kotlin-test`, JUnit Jupiter/Platform) to every non-platform module, including examples, and uses an `afterEvaluate` heuristic to attach the build-internal `:build-platform` to resolvable configurations that extend a project dependency (excluding `sbomRuntimeClasspath` so internal alignment BOMs never pollute published SBOMs). Narrowing either requires a deliberate lock refresh (`scripts/refresh-dependency-locks.sh`) and a published-POM comparison. The Windows `staged-consumer` job also uploads a `release-repository` that `publish.yml` never uses (it consumes the Ubuntu artifact); it is kept so maintainers can inspect both platforms' staging output.
