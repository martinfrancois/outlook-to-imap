---
status: accepted
date: 2026-12-18
decision-makers: [martinfrancois]
consulted: [implementing coding agent]
informed: [Future maintainers and agents working on this repository]
---

# Apache artifacts wait 10 days in Renovate

## Context and Problem Statement

[ADR 0013](0013-dependency-updates-and-transitive-pins.md) makes Renovate wait 7 days after a
release before it proposes the update. Renovate dates a Maven release by the `Last-Modified` header
of its POM on Maven Central. For Apache projects that is the time the artifacts were uploaded to
Apache's staging repository, before the release vote starts. The vote normally runs at least 72
hours, so the 7 days end about 4 days after the release really happened.

[Renovate's Surefire 3.7.0 pull request](https://github.com/martinfrancois/outlook-to-imap/pull/79)
shows it. All times are UTC:

| Event | Time |
|---|---|
| POM `Last-Modified` on Maven Central, the date Renovate uses | 2026-12-10 01:17:46 |
| Vote opened on the Maven dev list | 2026-12-10 07:42:45 |
| Vote result: passed | 2026-12-13 09:36:23 |
| `maven-metadata.xml` on Maven Central updated | 2026-12-13 09:48:29 |
| Renovate opened the pull request | 2026-12-17 02:06:57 |

The release was 3 days and 16 hours old when the pull request opened.

## Decision Drivers

* The wait exists to give the community time to find a compromised release. It only works if it
  counts from the release.
* Security fixes must not wait.
* One rule for the whole repository is easier to check than a rule per artifact.

## Considered Options

* Wait 10 days for Apache artifacts
* Keep 7 days for every artifact
* Wait 10 days for every artifact

## Decision Outcome

Chosen option: "Wait 10 days for Apache artifacts", because 10 days from the staging upload is
about 7 days from the release, and the other datasources already date releases correctly.

`renovate.json` has a package rule for the `maven` datasource and the package names `org.apache.**`
with `minimumReleaseAge` "10 days". It sits after the other package rules so that no later rule
replaces the value. `vulnerabilityAlerts` still sets `minimumReleaseAge` to null. Renovate puts
those settings in the `force` block of every security rule, which wins over package rules, so a
security fix still skips the wait.

### Consequences

* Good, because an Apache release now gets about the same 7 days of public exposure as any other
  release before Renovate proposes it.
* Bad, because a routine Apache update arrives 3 days later than before.
* Neutral, because an Apache project with a group ID outside `org.apache` would need its own entry.
  The project uses none today.

### Confirmation

Run Renovate in lookup dry-run mode against the repository. An `org.apache` artifact whose POM
`Last-Modified` date is 8 days old must show as pending, and a non-Apache artifact of the same age
must not. On 2026-12-18,
with Renovate 45.43.2 and this repository's `renovate.json` on a test project that still used
Surefire 3.6.1, Surefire 3.7.0 was pending and `io.opentelemetry:opentelemetry-bom` 1.69.0, 7 days
old, was proposed.

## Pros and Cons of the Options

### Wait 10 days for Apache artifacts

Add one package rule that raises the wait to 10 days for `org.apache.**` on the `maven` datasource.

* Good, because it corrects the wait where the date is wrong and nowhere else.
* Bad, because it is a second release-age value next to the repository-wide one.

### Keep 7 days for every artifact

Leave `renovate.json` as it is.

* Good, because there is one value to read.
* Bad, because Apache updates arrive after about 4 days, which is the case the wait is meant to
  prevent.

### Wait 10 days for every artifact

Raise the repository-wide `minimumReleaseAge` to 10 days.

* Good, because there is still one value.
* Bad, because every other update waits 3 more days for no reason.

## More Information

* [Vote thread for Surefire 3.7.0](https://lists.apache.org/thread/bthj5bd7onn6psxb88kb4qboty35bclg)
* [Vote result for Surefire 3.7.0](https://lists.apache.org/thread/h8jcmwkd5zxolmzrlcbr8r6w2f6wj0xr)
* [Where the Renovate Maven datasource reads the release date](https://github.com/renovatebot/renovate/blob/45.43.2/lib/modules/datasource/maven/util.ts#L207)
* [Where Renovate forces the vulnerabilityAlerts settings on a security rule](https://github.com/renovatebot/renovate/blob/45.43.2/lib/workers/repository/init/vulnerability.ts#L163)
