# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Maven plugin which fails the build when a Polarion extension bundle would be rejected by
Polarion's own compatibility gate. It scans the packaged jar and its nested jars, and
reimplements the Jakarta compatibility scan Polarion 2606 runs at startup, so a green build
means a server which boots.

**Maven Central:** `com.intechcore:polarion-compatibility-maven-plugin`
**GitHub:** `git@github.com:intechcore/polarion-compatibility-maven-plugin.git`
**SonarCloud:** `intechcore_polarion-compatibility-maven-plugin`

## Build Commands

```bash
# Build and run tests
mvn clean test

# Build with coverage report
mvn clean verify

# Build and install locally
mvn clean install

# Run a single test class
mvn test -Dtest=PackageRulesTest

# Check code style
mvn checkstyle:check

# Check javadoc alone, without the rest of verify
mvn javadoc:javadoc-no-fork

# Read the goal documentation from the command line
mvn polarion-compatibility:help -Ddetail=true -Dgoal=check

# Skip the integration tests, which spawn one Maven build per project
mvn clean verify -Dinvoker.skip=true

# Run one integration test project
mvn verify -Dinvoker.test=legacy-bundle
```

## Architecture

- `CheckMojo` - the goal (`polarion-compatibility:check`), bound to `verify`.
- `BundleScanner` - walks the jar, recursing into nested jars, and dispatches each entry.
- `ForbiddenPackageVisitor` - ASM `ClassVisitor`, a mirror of Polarion's `JavaxDetectionVisitor`.
- `PackageRules` - substring matcher over forbidden packages, with optional allow entries.
- `RulesetLoader` - reads rulesets from resources, files, and inline configuration.
- `ManifestChecker`, `WebXmlChecker` - manifest, `web.xml` and `.jsp` checks.
- `HiveMindExportChecker` - Polarion 2612 check of contributed classes in exported packages, on by default.
- `ViolationReport` - renders findings for the build log.

## Landmines

### Nullability annotations do not go on arrays

`@NotNull byte[] bytes` annotates the primitive component and IDEA reports "Primitive type
members cannot be annotated". The JLS-correct form `byte @NotNull [] bytes` fixes IDEA but
breaks the build: QDox inside `maven-plugin-plugin:descriptor` cannot parse it, for object
arrays too. Array parameters and return types therefore carry no nullability annotation. Do not
add one back in either form.

### Parity with Polarion is the whole point

The reference implementation is `com/polarion/alm/install/extensions/validator/`. Read
`ExtensionsScanner`, `JakartaCompatibilityChecker` and `JavaxDetectionVisitor` before changing
detection. The README section "How Polarion checks this at runtime" documents them. Siemens'
own announcement is
<https://blogs.sw.siemens.com/polarion/polarion-2606-tomcat-11-custom-extension-update/>; it
names the problem but not the algorithm, so it is background rather than a specification.

Check the behavior against the released `com.polarion.alm.install:install` artifact for the
Polarion version you target. `javap -p -c` on that jar gives the current member names, the
parsing options and the package list. Notes taken from an earlier 2606 build are already out of
date: both constructors gained a second argument in the released 2606 artifact.

That artifact also makes an oracle possible. `JakartaCompatibilityChecker` is public, its
constructor takes the forbidden and excluded sets, and `isExtensionCompatible` takes a plain
`File`, so its verdict on a built bundle can be compared with this plugin's. It needs
`com.polarion.core.util:util`, `org.ow2.asm:asm`, `log4j-api` and `log4j-core` on the
classpath; the deployer's generated pom declares no dependencies.

Any change which makes this plugin **more lenient** than Polarion is a bug: the build goes green
and the server then refuses to start. Stricter is acceptable and several deliberate differences
already are, listed in the README.

### The HiveMind export check is not part of the gate

`checkHiveMindExports` does not mirror the Jakarta gate, and Polarion starts with a bundle it
reports. It mirrors `HiveMindXmlParser.resolveClass` of `com.polarion.platform.hivemind` 3.26.12
instead, read with `javap -p -c`. It is on by default (user decision, 2026-12-11), and its findings
say "Polarion 2612" so that nobody reads them as a gate failure. The README section
"Polarion 2612: exported packages and HiveMind" holds the mechanism.

It is 2612 only, and this was checked, not assumed: the 2606 artifacts in `~/.m2` have no
`HiveMindXmlParser` and no `AbstractHivemindModule`, and the 2606 server ships `jaxb-runtime` 4.0.1
without `DynamicImport-Package`. Recheck this when a new Polarion version arrives.

Its rule came from a trace, not from a guess. With `-Dosgi.debug` and `debug/loader=true`, Equinox
logged `BundleLoader[org.glassfish.jaxb.runtime].findClass(<workflow function>)` called from
`findBundleByScanningAll`. On 28 bundles of the original fleet the rule reported exactly the four
bundles which hotreload refused after a cold start. A first guess, "an exported package holds a
class of `web.xml`", reported 17 and was wrong. Check a change to the rule against real bundles
the same way.

### Matching is a plain substring search, not a prefix or boundary match

`content.replace('/', '.')` then `contains(forbiddenPackage)`, copied from
`JakartaCompatibilityChecker.hasForbiddenPackages`. Consequences that look like bugs but
are not:

- `javax.transaction` matches `javax.transaction.xa.XAResource`, a JDK package.
- `javax.annotation` matches `javax.annotation.processing.Processor`, a JDK package.
- A `Bundle-ClassPath` entry naming `javax.mail-1.6.2.jar` fails, with no class involved.

An earlier version used prefix matching plus a capitalization heuristic on dotted string
literals, and shipped allow entries for the two JDK subpackages. All of that made the plugin
more lenient than the gate. Do not reintroduce it.

### The default ruleset must stay identical to Polarion's list

`ruleset-jakarta.txt` is `ExtensionsScanner.KNOWN_PACKAGES`, 22 entries, verbatim. Extra
Jakarta packages belong in `ruleset-jakarta-extended.txt`, which is opt-in.

### Only a freshly cleaned build proves anything about a real extension

`mvn verify` without `clean` reassembles the bundle over a stale `target/`, so the scan reads the
nested jars of the previous dependency set and reports a verdict for a bundle nobody has. That has
produced a wrong answer twice: a fleet survey where five extensions failed on jars built against a
pre-Jakarta `generic.app`, and a dependency downgrade which still reported the jar of the upgrade.
Use `mvn clean verify` whenever the result is meant to say something about the extension.

### ASM parsing options must stay at 6

`ForbiddenPackageVisitor.PARSING_OPTIONS` is `SKIP_DEBUG | SKIP_FRAMES`, the value Polarion
passes to `ClassReader.accept`. `visitLocalVariable` therefore never fires in either
implementation; the override is kept only so the two stay comparable.

A `static final String` lives in a `ConstantValue` attribute, which ASM passes as the `value`
argument of `visitField`. Neither implementation checks it. That is why `ph-base` declaring
`"javax.activation.debug"` and `xmlbeans` declaring `"javax.xml.soap.character-set-encoding"`
do not fail: the constants are never loaded with `ldc` inside the bundle.

## Testing

JUnit 5 and AssertJ. `TestArchives` writes real class files with ASM `ClassWriter` and packs
them into in-memory jars, so the tests need no fixture files. A hand-rolled byte prefix will not
survive `ClassReader`.

`CheckMojoTest` drives the goal through a reflective field setter. Maven applies
`@Parameter(defaultValue = ...)` through its configurator, which `new CheckMojo()` never runs,
so every default the test relies on has to be set explicitly in `setUp`. Forgetting
`checkClasses` makes the scan silently find nothing.

### Integration tests

That reflective setter is also the reason `src/it` exists. Nothing in the unit tests exercises
the plugin descriptor, the `@Parameter` defaults, or the binding to the `verify` phase.
`maven-invoker-plugin` runs the goal from a real pom in a real build instead, one Maven process
per project:

| Project | Expects |
|---|---|
| `clean-bundle` | a jar naming `jakarta` only, build succeeds |
| `legacy-bundle` | a jar loading `javax.servlet.Filter`, build fails with the report |
| `survey-mode` | the same jar with `failOnViolation=false`, build succeeds with a warning |

Each carries an `invoker.properties` setting `invoker.goals = verify`, because the goal binds to
`verify` and the invoker default phase is `package`. Each carries a `verify.groovy` which reads
`build.log` and asserts what the build printed; a failing assertion fails the integration test.

The javax reference in a fixture comes from a method returning the name, never from a
`static final String`. A constant field lives in a `ConstantValue` attribute, which neither this
plugin nor Polarion inspects, so the fixture would pass and prove nothing.

## Code Style

Checkstyle with a customized Google style: 4-space indentation, 160 character line limit. Run
`mvn checkstyle:check` to verify. A warning fails the build.

Javadoc is gated the same way. `maven-javadoc-plugin` runs at `verify` with `failOnWarnings`, so
a missing `@param`, `@return` or `@throws` fails an ordinary build, not only a release. The
plugin's `show` parameter is left at its default of `protected`, which covers public and
protected members alike. Every one of them carries complete tags; keep it that way when adding
one.

Two consequences worth knowing:

- A public class needs an explicit constructor with javadoc. An implicit one cannot be
  documented, and javadoc reports it. `CheckMojo` carries one for that reason.
- A type which is only ever built internally should declare a private constructor instead, which
  javadoc then ignores. `BundleScanner.ScanResult` does.

## Release

1. Run the `Bump Version & Release` workflow with `patch`, `minor` or `major`. It writes the
   version to `pom.xml` and `README.md`, moves the Unreleased entries of `CHANGELOG.md` into a
   section for the new version, commits, tags `vX.Y.Z` and pushes.
2. The tag triggers `release.yml`: tests, publish to Maven Central, GitHub Release with the
   notes of that section, then a commit that returns `main` to the next `-SNAPSHOT`. The release carries the jars, the pom
   and a signed provenance bundle (`actions/attest-build-provenance`, `*.intoto.jsonl`).
   Releases are immutable: `gh release create` attaches every file in one call, and the
   workflow stops before Maven Central when the release exists already.

`bump-version.yml` rewrites `<version>X.Y.Z</version>` in `README.md` with a global sed. Any
other version literal in the README will drift, so do not pin one.
