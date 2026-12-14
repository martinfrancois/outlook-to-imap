---
status: accepted
date: 2026-12-14
decision-makers: [martinfrancois]
consulted: [implementing coding agent]
informed: [Future maintainers and agents working on this repository]
---

# Require Java 25 for the jar

## Context and Problem Statement

The release build and container already use Java 25. The jar still targets Java 21 under
[ADR 0011](0011-java-21-minimum-and-every-lts-tested.md).
[Renovate proposed Java 25](https://github.com/martinfrancois/outlook-to-imap/pull/72)
for the jar. Should the jar keep working on older Java installations?

## Decision Drivers

* The oldest JDK in CI must compile the jar.
* People running the jar need to know when to upgrade Java.
* A new LTS release should enter the test matrix without a workflow change.

## Considered Options

* Require Java 25
* Keep Java 21

## Decision Outcome

Chosen option: "Require Java 25", because it gives the jar and the container the same minimum
runtime. The maintainer accepted the loss of compatibility with Java 21 through 24.

Keep the LTS policy from [ADR 0011](0011-java-21-minimum-and-every-lts-tested.md).
CI adds newer LTS releases from endoflife.date to the committed list. Raising the minimum again
requires approval on the [Dependency Dashboard](https://github.com/martinfrancois/outlook-to-imap/issues/11).

### Consequences

* Jar users on an older runtime must install Java 25 or newer before upgrading.
* Container users need no change to the host.
* The committed list starts at 25 even when endoflife.date is unavailable.

### Confirmation

Check that the first entry in the committed list in the CI workflow matches
`maven.compiler.release` in `pom.xml`. The `lts` job must include Java 25 and exclude Java 21.
Run `./mvnw -B verify` with JDK 25.

## Pros and Cons of the Options

### Require Java 25

Compile for Java 25 and run CI on every LTS release from 25 onward.

* Good, because the oldest runtime tested for the jar matches the runtime in the image.
* Bad, because an existing installation on Java 21 needs a runtime upgrade.

### Keep Java 21

Keep compiling for Java 21 and testing both Java 21 and Java 25.

* Good, because existing jar installations keep working without a runtime upgrade.
* Bad, because every change still needs to run on an older JDK than the one in the image.
