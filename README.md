# Studio Schedule Approvals

[Run Studio](https://simplyharbans.github.io/workspace/#/demo) · [Architecture](https://simplyharbans.github.io/timbre/) · [All components](https://simplyharbans.github.io/#projects) · [Port Call](https://simplyharbans.github.io/port-call/) · [Engineering blog](https://simplyharbans.github.io/blog/)

**Staff workflow · Java, Spring Security and Spring AI**

## Keep an AI draft outside the booking transaction

[Launch a private Codespace](https://codespaces.new/SimplyHarbans/studio-schedule-approvals) · [Sign-in and Docker instructions](intake/#start-with-a-private-instance) · [Orchestrator](intake/src/main/java/studio/timbre/DraftService.java) · [Evaluation gate](intake/checks/live/evaluate.py)

A cancellation can contain every field needed to book a room. Try it beside a genuine request. Follow a proposal through evidence checks and a blind second reading, then inspect the timing and decision for each stage. A staff member still owns the booking. The private Docker instance runs inference on its own CPU. Use synthetic data only. Codespaces consumes your GitHub allowance.

Start with the [authenticated service](intake/). Compare the [paired model results](intake/checks/eval/) with the [recorded replay](https://simplyharbans.github.io/ai-engineering/#evaluation). Inspect the [server and restart checks](intake/checks/evidence/2026-12-14-server-workflow/) for the recovery boundary.

Export a closed workspace case and run the [independent Python review](https://github.com/SimplyHarbans/timbre-acceptance/tree/master/workspace-review). The public Studio uses local browser storage. The CLI proposal exchange below is a separate exercise.

---

[**Sign in to the rehearsal desk locally**](intake/) · [Open the guest workspace](https://simplyharbans.github.io/workspace/) · [Reproduce the Spring AI comparison](intake/checks/eval/)

The new [staff application](intake/) runs Spring Boot 4.2, Spring Security and Spring AI 2.1. A coordinator reviews a message, confirms the requirements, handles a room conflict and checks the final invoice against the accepted price. The model is optional. The original planning and approval exercises below run separately.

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

## Run the example

Use JDK 17 or newer and Maven 3.9 or newer. From this repository root:

```sh
mvn clean verify
```

The tests are the executable demonstration. They create fictional bookings and establish authenticated subjects in Spring Security's context with no passwords or web server. Maven may download build dependencies on the first run.

## Follow a move

| Operation | Required authority | Effect |
| --- | --- | --- |
| Propose a move | `ROLE_COORDINATOR` | Records an immutable proposal for a booking revision and destination. |
| Approve and apply | `ROLE_APPROVER` | Applies the exact proposed move if a different subject approves and both the revision and destination are still valid. |

In the fixture, Ridge Meridian occupies the Live Room at 14:00–16:00. A coordinator proposes moving it to 16:00–18:00. The schedule changes only when an eligible approver applies the proposal. If a second proposal claims the same destination first, the later approval fails with the schedule intact. Room availability uses half-open intervals, so adjacent reservations can share a boundary.

`SecuredSchedule` reads the actor and exact authorities from `SecurityContextHolder` for each call. Missing, unauthenticated, anonymous and remember-me identities are rejected, as are identities without a stable subject name. A subject with both authorities still needs a different approver. `Schedule` enforces those rules and holds a single lock across validation and mutation. Successful approval increments the booking revision and consumes the proposal. Tests cover denied calls, stale proposals, overlap checks, replay and competing approvals.

## Review a pair

In a second fixture only Ridge Meridian is booked. The incoming band wants that exact slot. Splitting the move and replacement into two writes would let a third band take the newly available room. The service validates both effects before changing either booking. It checks the current revision, new time, incoming ID and reviewer while holding the same lock.

Choose **Move the reservation** in the [React example](https://github.com/SimplyHarbans/studio-schedule-review). Download `proposal.tsv`, then run these commands from this repository with the file in your current directory.

```sh
javac -d out src/main/java/studio/Schedule.java src/main/java/studio/PairReplay.java
java -cp out studio.PairReplay --approve-fixture proposal.tsv
```

Paste the single output line back into React. The two supported later start times are 960 and 1080 minutes after midnight. Each replay creates an isolated one-day schedule. The CLI uses two fictional subjects. Its return file demonstrates data exchange and carries no authentication. Spring callers use `SecuredSchedule.proposePair` and `approve` with actual context-derived subjects. These examples do not change the Timbre calendar.

## Scope

The example models moves for one studio, in local studio time, inside one JVM. State disappears on restart. It has no login provider, HTTP endpoint, durable audit log, rejection action or expiry policy for pending proposals. A production integration would need an authentication provider that supplies a canonical, immutable subject ID through `Authentication.getName()`, plus durable transactional storage to preserve the same checks across instances. The React example can be used independently.
