# Timbre Studio · Authenticated Spring AI service

[Portfolio in one minute](https://simplyharbans.github.io/#overview) · [Verify the version behind a result](https://simplyharbans.github.io/blog/printed-ticket/)

<a id="keep-an-ai-draft-outside-the-booking-transaction"></a>

## A cancellation can look exactly like a booking

A message can contain a room, a time and a group size and still ask to cancel. I built a Java 21 service in which the model proposes fields, a second pass checks the original message, and a staff member decides whether to proceed.

[Read the orchestrator](intake/src/main/java/studio/timbre/DraftService.java) · [Inspect the evaluation gate](intake/checks/live/evaluate.py) · [Explore 16 traces](https://simplyharbans.github.io/studio-ai/)

Spring Security protects the staff workspace. The application owns pricing, approval and reservation state. A provider timeout leaves a manual route and a trace of the failure.

The [authenticated workspace](intake/) is a standalone Java 21 application. The repository root builds the separate [Java 17 proposal CLI](#schedule-change-cli) and [in-memory scheduling example](#copperline-demonstration).

[Read the incident investigation](https://simplyharbans.github.io/blog/ready-but-unavailable/) · [Run the signed-in workspace](intake/)

## Run privately

[Launch a private Codespace](https://codespaces.new/SimplyHarbans/studio-schedule-approvals) · [Sign-in and Docker instructions](intake/#start-with-a-private-instance)

Compare a cancellation with a genuine request. Follow a proposal through evidence checks and a blind second reading, then inspect the timing and decision for each stage. A staff member still owns the booking. The private Docker instance runs inference on its own CPU. Use synthetic data only. Each reviewer starts their own instance. To keep it free, use a personal account with [included compute and storage](https://docs.github.com/en/codespaces/troubleshooting/troubleshooting-included-usage) remaining and paid use blocked. Choose two cores, keep port 8080 private and delete your Codespace after exporting any results you need. Alternatively, inspect the recorded traces or run locally.

[Private launch check](https://github.com/SimplyHarbans/studio-schedule-approvals/actions/runs/49390842294) exercised the devcontainer startup command with secure cookies, an isolated HTTPS proxy, four live model cases and a restart. The check ran on a disposable CI machine. GitHub handles account sign-in and forwarded ports in a real Codespace.

### What the live container actually did

[Inspect all 16 traces](https://simplyharbans.github.io/studio-ai/) · [Read the CPU incident](https://simplyharbans.github.io/blog/ready-but-unavailable/) · [Compare the reviewer prompts](https://github.com/SimplyHarbans/studio-schedule-approvals/compare/c154b77073f8dc016d16bcc3220b7824650967e1...a5491790261cbd87bd3800b5dc809aecf729aeb0)

| CPU run with Qwen2.5 1.5B | Clear requests matched | Unsuitable withheld | Unavailable | Draft p95 |
| --- | --- | --- | --- | --- |
| [Library path failure](https://github.com/SimplyHarbans/studio-schedule-approvals/actions/runs/49385945271) | 0/8 | 0/8 | 16 | 25.05 s |
| [Corrected runtime](https://github.com/SimplyHarbans/studio-schedule-approvals/actions/runs/49388057977) | 4/8 | 8/8 | 0 | 15.32 s |
| [Revised reviewer](https://github.com/SimplyHarbans/studio-schedule-approvals/actions/runs/49389162488) | 6/8 | 8/8 | 0 | 16.55 s |

I used the same 16 synthetic requests and model manifest in each run. A provider timeout earns no credit for withholding a draft. Both working runs made 23 model calls. The revised prompt recovered two requests and still missed two Norwegian ones. I used these examples for tuning, so I would measure fresh enquiries and manual entry time before extending the pilot.

The [release checks](https://github.com/SimplyHarbans/studio-schedule-approvals/actions/runs/49389162488) exercise both the live Docker image and manual fallback. The same revision passed 38 Java tests, six evaluator tests, seven checks across process restart and Chromium journeys through sign-in, review, persistence and logout.

The [16-case evaluation](intake/checks/live/) checks two passes of one model. The earlier [paired model results](intake/checks/eval/) and [recorded replay](https://simplyharbans.github.io/ai-engineering/#evaluation) compare two model sizes on 11 requests. The [server and restart checks](intake/checks/evidence/2026-12-14-server-workflow/) cover persistence separately.

Export a closed workspace case and run the [independent Python review](https://github.com/SimplyHarbans/timbre-acceptance/tree/master/workspace-review). The public Studio uses local browser storage. The CLI proposal exchange below is a separate exercise.

## Can a successful transaction leave the wrong time on screen?

A rehearsal moves from 10:00 to 13:00. The schedule commits the agreed time. The front desk still sees 10:00 because a query copied the schedule before a pending JDBC batch ran.

I wrote a [standalone Java and H2 regression test](intake/src/test/java/studio/timbre/ScheduleExportTest.java) to reproduce this failure. The same test runs the batch before taking the snapshot, then rolls the change back in a separate scenario. A second database connection checks what another reader can see before and after commit.

From the repository root with Java 21 and Maven, run the three cases.

```sh
mvn -f intake/pom.xml -Dtest=ScheduleExportTest test
```

This is an isolated example of statement ordering. The [staff booking service](intake/src/main/java/studio/timbre/WorkspaceService.java) has its own transaction and recovery tests.

## Schedule change CLI

[Companion React example](https://github.com/SimplyHarbans/studio-schedule-review) · [More studio projects](https://simplyharbans.github.io/#timbre)

A fictional studio lets coordinators propose moves to existing reservations and gives a second person the final say. This example shows how to enforce that rule at the scheduling service, where every write goes through the same checks.

## Review a Timbre booking

Use JDK 17+ and Maven 3.9+. Build the CLI and copy its JSON reader dependencies.

```sh
mvn clean verify dependency:copy-dependencies -DincludeArtifactIds=jackson-databind,jackson-core,jackson-annotations
```

Download a proposal from [Studio Schedule Review](https://github.com/SimplyHarbans/studio-schedule-review). The reviewer supplies the report separately. For a first run, use the React repository’s `src/fixtures/timbre-pilot-report.json`. Put it and the downloaded proposal in the Java repository directory as `timbre-pilot-report.json` and `timbre-proposal.tsv`. Use a new directory name for an independent review exercise.

```sh
java -cp "target/classes:target/dependency/*" studio.BookingReview inspect timbre-pilot-report.json timbre-proposal.tsv
java -cp "target/classes:target/dependency/*" studio.BookingReview approve timbre-pilot-report.json timbre-proposal.tsv reviews-demo > timbre-decision.tsv
```

On Windows use a semicolon between the two classpath entries. Open `timbre-decision.tsv` in the browser review. The returned line binds the result to the exact proposal. Try `decline` with a different ledger directory. Repeat either action with the same proposal and directory to see the recorded decision. A later contradictory action in that same ledger returns the original decision.

To exercise an outdated proposal, make a copy of the report and change the booking’s start from `10:00` to `13:00` in its `bookings` entry. Rerun the previous command with that copy. The receipt is `outdated`, even if a decision was recorded earlier. An observed occupied destination also returns `outdated`. Neither outcome changes the earlier review. An absent booking is outdated as well.

This CLI reviews a single synthetic booking against report facts. It does not infer availability from an empty slot, order snapshots by age, authenticate a reviewer, transfer consent, quote a new price, or edit a calendar. Choose the applicable snapshot independently. The local decision ledger makes the first review sticky per proposal ID and uses a local filesystem lock and atomic rename. Its TSV files can be edited by anyone with filesystem access.

## Copperline demonstration

### Run the example

Use JDK 17 or newer and Maven 3.9 or newer. From this repository root:

```sh
mvn clean verify
```

The tests are the executable demonstration. They create fictional bookings and establish authenticated subjects in Spring Security's context with no passwords or web server. Maven may download build dependencies on the first run.

### Follow a move

| Operation | Required authority | Effect |
| --- | --- | --- |
| Propose a move | `ROLE_COORDINATOR` | Records an immutable proposal for a booking revision and destination. |
| Approve and apply | `ROLE_APPROVER` | Applies the exact proposed move if a different subject approves and both the revision and destination are still valid. |

In the fixture, Ridge Meridian occupies the Live Room at 14:00–16:00. A coordinator proposes moving it to 16:00–18:00. The schedule changes only when an eligible approver applies the proposal. If a second proposal claims the same destination first, the later approval fails with the schedule intact. Room availability uses half-open intervals, so adjacent reservations can share a boundary.

`SecuredSchedule` reads the actor and exact authorities from `SecurityContextHolder` for each call. Missing, unauthenticated, anonymous and remember-me identities are rejected, as are identities without a stable subject name. A subject with both authorities still needs a different approver. `Schedule` enforces those rules and holds a single lock across validation and mutation. Successful approval increments the booking revision and consumes the proposal. Tests cover denied calls, stale proposals, overlap checks, replay and competing approvals.

### Review a pair

In a second fixture only Ridge Meridian is booked. The incoming band wants that exact slot. Splitting the move and replacement into two writes would let a third band take the newly available room. The service validates both effects before changing either booking. It checks the current revision, new time, incoming ID and reviewer while holding the same lock.

Choose **Move the reservation** in the [React example](https://github.com/SimplyHarbans/studio-schedule-review). Download `proposal.tsv`, then run these commands from this repository with the file in your current directory.

```sh
javac -d out src/main/java/studio/Schedule.java src/main/java/studio/PairReplay.java
java -cp out studio.PairReplay --approve-fixture proposal.tsv
```

Paste the single output line back into React. The two supported later start times are 960 and 1080 minutes after midnight. Each replay creates an isolated one-day schedule. The CLI uses two fictional subjects. Its return file demonstrates data exchange and carries no authentication. Spring callers use `SecuredSchedule.proposePair` and `approve` with actual context-derived subjects. These examples do not change the Timbre calendar.

### Scope

The Copperline example models moves for one studio, in local studio time, inside one JVM. State disappears on restart. It has no login provider, HTTP endpoint, durable audit log, rejection action or expiry policy for pending proposals. A production integration would need an authentication provider that supplies a canonical, immutable subject ID through `Authentication.getName()`, plus durable transactional storage to preserve the same checks across instances. The React example can be used independently.

---

[Harbans Singh Grewal](https://github.com/SimplyHarbans) · [Software Delivery Intelligence](https://simplyharbans.github.io/ai-engineering/#walkthrough) · [Studio architecture](https://simplyharbans.github.io/timbre/) · [All components](https://simplyharbans.github.io/#projects) · [Engineering blog](https://simplyharbans.github.io/blog/) · [CV](https://simplyharbans.github.io/cv/)
