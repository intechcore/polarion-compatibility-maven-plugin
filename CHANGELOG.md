# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

Releases before 0.1.3 are listed on the
[GitHub releases page](https://github.com/intechcore/polarion-compatibility-maven-plugin/releases).

## [Unreleased]

## [0.2.0] - 2026-12-11

### Added
- Check `checkHiveMindExports` for Polarion 2612, on by default. It reports a class contributed in
  `hivemodule.xml` whose package the bundle exports outside its symbolic name. Polarion resolves
  such a class by scanning all bundles, so `org.glassfish.jaxb.runtime` can wire itself to the
  package, and the bundle then cannot be redeployed without a restart. Polarion 2606 does not
  scan this way, so a 2606 build can turn the check off.

### Changed
- CI tests on Linux and Windows with Java 21 and 25.
- CodeQL runs as the GitHub default setup instead of a workflow.
- A release fails early when its GitHub release exists already. Releases are immutable and
  get all their files in one step.
- The version bump moves the Unreleased entries of this changelog into a section for
  the new version. The GitHub release takes its notes from that section.

### Fixed
- The comments of both Jakarta rulesets name the package list field of the released Polarion
  2606, `ExtensionsScanner.KNOWN_PACKAGES`, not `DEFAULT_PACKAGES` of the early access build.

## [0.1.3] - 2026-09-24

### Security
- OpenSSF Scorecard runs weekly and on every push to `main`. The README shows its badge.
- CodeQL also analyzes the GitHub Actions workflows.
- A new `lint` job in CI runs actionlint and zizmor on the workflows.
- Every workflow sets read-only default permissions. Checkouts keep no credentials,
  except the two that push the version commit.
- Workflow expressions reach the shell through environment variables only.
- The release builds without the Maven cache and creates the GitHub release with the
  `gh` CLI instead of a third-party action.
- Renovate pins every GitHub Action by its commit digest.
- GitHub releases after 0.1.2 carry the pom and a signed build provenance bundle (`*.intoto.jsonl`).
- Renovate takes its common rules from the shared preset `github>intechcore/renovate-config`.
- The shared preset also turns on OSV vulnerability alerts.
